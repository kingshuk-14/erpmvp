package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The supplier portal (SRC-011). Every call starts from the signed-in login: its portal account names the one vendor (or applicant registration) it belongs to, every row
 * returned or written is that vendor's, and a document of another vendor is reported as not found (not as forbidden, so existence is not revealed). Work that goes
 * through the document engine (bids, questionnaire answers, document references) runs with a derived principal that holds only the permissions of those documents;
 * the portal login itself holds {@code src.portal.*} and nothing else. Competitor prices, scoring rules and internal scores are never part of a response.
 */
@Service
public class PortalService {
    private static final Set<String> ENGINE_PERMISSIONS = Set.of("src.bid.read", "src.bid.create", "src.bid.update", "src.bid.submit", "src.bid.withdraw",
            "src.rfxresp.read", "src.rfxresp.create", "src.rfxresp.update", "src.rfxresp.submit", "src.supdoc.read", "src.supdoc.create", "src.supdoc.update");
    private static final Set<String> RELEASED = Set.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED", "CLOSED");
    private final SrcKit kit;
    private final DocEngine engine;
    private final ProcurementFacts procurement;

    public PortalService(SrcKit kit, DocEngine engine, ProcurementFacts procurement) {
        this.kit = kit;
        this.engine = engine;
        this.procurement = procurement;
    }

    private SrcCore core() { return kit.core(); }

    /** Who the login is: its account, the vendor and/or registration it may see. */
    public record Who(String username, String account, String vendor, String registration, String displayName) {}

    public Who who(Principal p) {
        for (Doc a : core().byField(SrcDocTypes.PORTALACCT, "username", p.username())) {
            if (!"ACTIVE".equals(a.status())) continue;
            String vendor = Data.str(a.data(), "vendor");
            String reg = Data.str(a.data(), "registration");
            // an applicant whose registration has been approved becomes the vendor
            if (vendor == null && reg != null) vendor = core().store().find(SrcDocTypes.SUPPLIER_REG, reg).map(r -> Data.str(r.data(), "partnerNumber")).orElse(null);
            return new Who(p.username(), a.number(), vendor, reg, Data.str(a.data(), "displayName"));
        }
        throw new PlatformException.Forbidden("This login is not linked to an active supplier portal account.");
    }

    /** The vendor number of a portal login (W2: payment status); refuses anyone who is not a portal supplier. */
    public String vendorOfLogin(Principal p) { return vendorOnly(p).vendor(); }

    private PortalRateLimit limiter;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLimiter(PortalRateLimit limiter) { this.limiter = limiter; }

    private Who vendorOnly(Principal p) {
        if (limiter != null) limiter.check(p);
        Who w = who(p);
        if (w.vendor() == null) throw new PlatformException.Forbidden("This function opens when your registration has been approved.");
        return w;
    }

    private Principal derived(Principal p) {
        return new Principal(p.userId(), p.username(), p.displayName(), ENGINE_PERMISSIONS, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    public Map<String, Object> me(Principal p) {
        Who w = who(p);
        Map<String, Object> out = Data.mapOf("username", w.username(), "displayName", w.displayName(), "vendor", w.vendor(), "registration", w.registration(), "account", w.account());
        return out;
    }

    // ---- sourcing events ----------------------------------------------------------------------------------------------------------------

    private static List<String> invitees(Doc rfq) { return rfq.data().get("invitees") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of(); }

    /** An invited supplier may see an event; so may every portal supplier when the event is open and src.events.public_enabled is on (SRC-005). */
    private boolean reaches(Doc rfq, String vendor) {
        return invitees(rfq).contains(vendor) || (Data.bool(rfq.data(), "publicEvent") && core().config().bool(com.alphaxine.alphavyne.src.api.SrcW2.CFG_PUBLIC_EVENTS, "*"));
    }

    private Doc event(String number, String vendor) {
        Doc rfq = core().store().find(SrcDocTypes.RFQ, number).orElseThrow(() -> new PlatformException.NotFound("Event " + number + " not found."));
        if (!reaches(rfq, vendor) || "DRAFT".equals(rfq.status()) || "CANCELLED".equals(rfq.status())) throw new PlatformException.NotFound("Event " + number + " not found.");
        return rfq;
    }

    private Doc myBid(String rfq, String vendor) {
        for (Doc b : core().byField(SrcDocTypes.BID, "rfq", rfq)) if (vendor.equals(Data.str(b.data(), "vendor")) && !"WITHDRAWN".equals(b.status()) && !"REJECTED".equals(b.status())) return b;
        return null;
    }

    private Doc myResponse(String rfq, String vendor) {
        for (Doc r : core().byField(SrcDocTypes.RFXRESP, "rfq", rfq)) if (vendor.equals(Data.str(r.data(), "vendor"))) return r;
        return null;
    }

    private Map<String, Object> eventSummary(Doc rfq, String vendor) {
        Doc bid = myBid(rfq.number(), vendor);
        Doc resp = myResponse(rfq.number(), vendor);
        return Data.mapOf("number", rfq.number(), "title", Data.str(rfq.data(), "title"), "rfxType", Data.str(rfq.data(), "rfxType") == null ? "RFQ" : Data.str(rfq.data(), "rfxType"), "status", rfq.status(),
                "deadline", Data.str(rfq.data(), "deadline"), "currency", Data.str(rfq.data(), "currency"), "myBid", bid == null ? null : bid.status(), "myResponse", resp == null ? null : resp.status());
    }

    public List<Map<String, Object>> events(Principal p) {
        Who w = vendorOnly(p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : core().all(SrcDocTypes.RFQ)) if (reaches(r, w.vendor()) && !"DRAFT".equals(r.status()) && !"CANCELLED".equals(r.status())) out.add(eventSummary(r, w.vendor()));
        return out;
    }

    public Map<String, Object> eventDetail(Principal p, String number) {
        Who w = vendorOnly(p);
        Doc rfq = event(number, w.vendor());
        Map<String, Object> out = eventSummary(rfq, w.vendor());
        out.put("description", Data.str(rfq.data(), "description"));
        out.put("lines", Data.lines(rfq.data()));
        List<Map<String, Object>> qs = new ArrayList<>();
        for (Map<String, Object> q : QuestionnaireService.questions(rfq)) {   // never the scoring rule, weight or knock-out flag; a choice shows its option names only
            Map<String, Object> v = new LinkedHashMap<>();
            for (String k : List.of("qNo", "section", "question", "qtype", "mandatory")) if (q.containsKey(k)) v.put(k, q.get(k));
            if ("CHOICE".equals(Data.str(q, "qtype"))) {
                List<String> opts = new ArrayList<>();
                for (String part : String.valueOf(Data.str(q, "scoring")).split(";")) if (part.contains("=")) opts.add(part.substring(0, part.indexOf('=')).trim());
                v.put("options", opts);
            }
            qs.add(v);
        }
        out.put("questions", qs);
        Doc bid = myBid(number, w.vendor());
        Doc resp = myResponse(number, w.vendor());
        out.put("bid", bid);
        out.put("response", resp);
        return out;
    }

    @Transactional
    public Doc saveBid(Principal p, String number, Map<String, Object> header, List<Map<String, Object>> lines, boolean submit) {
        Who w = vendorOnly(p);
        Doc rfq = event(number, w.vendor());
        Principal ep = derived(p);
        boolean parallel = header.get("revisionOf") != null || header.get("alternativeOf") != null;   // SRC-006: a revision or an alternative is a bid of its own
        Doc existing = parallel ? null : myBid(number, w.vendor());
        if (existing != null && !"DRAFT".equals(existing.status())) throw new PlatformException.Conflict("Your bid " + existing.number() + " is " + existing.status() + " and can no longer be changed; withdraw it first.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("rfq", number);
        h.put("companyCode", rfq.companyCode());
        h.put("vendor", w.vendor());
        h.put("currency", Data.str(rfq.data(), "currency"));
        h.put("docDate", core().today().toString());
        for (String k : List.of("validUntil", "leadTimeDays", "paymentTerms")) if (header.get(k) != null) h.put(k, header.get(k));
        if (parallel) for (String k : List.of("revisionOf", "alternativeOf", "alternativeLabel")) if (header.get(k) != null) h.put(k, header.get(k));   // technicalScore is the buyer's, never the supplier's
        Doc bid = existing == null ? engine.create("src", SrcDocTypes.BID, h, lines, ep) : engine.update("src", SrcDocTypes.BID, existing.number(), h, lines, existing.version(), ep);
        return submit ? engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), ep) : bid;
    }

    @Transactional
    public Doc withdrawBid(Principal p, String number) {
        Who w = vendorOnly(p);
        event(number, w.vendor());
        Doc bid = myBid(number, w.vendor());
        if (bid == null) throw new PlatformException.NotFound("You have no bid for " + number + ".");
        return engine.transition("src", SrcDocTypes.BID, bid.number(), "withdraw", Map.of(), derived(p));
    }

    @Transactional
    public Doc saveResponse(Principal p, String number, List<Map<String, Object>> answers, boolean submit) {
        Who w = vendorOnly(p);
        Doc rfq = event(number, w.vendor());
        if (!"PUBLISHED".equals(rfq.status())) throw new PlatformException.Conflict("Event " + number + " is " + rfq.status() + " and no longer takes answers.");
        Principal ep = derived(p);
        Doc existing = myResponse(number, w.vendor());
        Map<String, Object> h = Data.mapOf("rfq", number, "vendor", w.vendor(), "companyCode", rfq.companyCode());
        if (existing != null && !"DRAFT".equals(existing.status())) throw new PlatformException.Conflict("Your answers are " + existing.status() + " and can no longer be changed.");
        Doc r = existing == null ? engine.create("src", SrcDocTypes.RFXRESP, h, answers, ep) : engine.update("src", SrcDocTypes.RFXRESP, existing.number(), h, answers, existing.version(), ep);
        return submit ? engine.transition("src", SrcDocTypes.RFXRESP, r.number(), "submit", Map.of(), ep) : r;
    }

    // ---- auctions -------------------------------------------------------------------------------------------------------------------------

    public List<Map<String, Object>> auctions(Principal p) { return kit.auctions().forVendor(vendorOnly(p).vendor()); }

    public Map<String, Object> auction(Principal p, String number) {
        String vendor = vendorOnly(p).vendor();
        Doc a = core().store().find(SrcDocTypes.AUCTION, number).orElseThrow(() -> new PlatformException.NotFound("Auction " + number + " not found."));
        if (!AuctionService.list(a, "invitees").contains(vendor) || "DRAFT".equals(a.status()) || "CANCELLED".equals(a.status())) throw new PlatformException.NotFound("Auction " + number + " not found.");
        return kit.auctions().supplierView(number, vendor);
    }

    @Transactional
    public Map<String, Object> auctionBid(Principal p, String number, long price) {
        String vendor = vendorOnly(p).vendor();
        auction(p, number);
        return kit.auctions().bid(number, vendor, price, p.username());
    }

    // ---- orders ---------------------------------------------------------------------------------------------------------------------------

    private List<ProcurementFacts.OrderLine> lines(String vendor) {
        List<ProcurementFacts.OrderLine> out = new ArrayList<>();
        // only orders that have been released to the supplier (not drafts, orders waiting for approval or cancelled ones)
        for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) if (vendor.equals(l.vendor()) && RELEASED.contains(l.poStatus())) out.add(l);
        return out;
    }

    private List<ProcurementFacts.OrderLine> order(String po, String vendor) {
        List<ProcurementFacts.OrderLine> ls = lines(vendor).stream().filter(l -> l.po().equals(po)).toList();
        if (ls.isEmpty()) throw new PlatformException.NotFound("Order " + po + " not found.");
        return ls;
    }

    public List<Map<String, Object>> orders(Principal p) {
        String vendor = vendorOnly(p).vendor();
        Map<String, List<ProcurementFacts.OrderLine>> by = new LinkedHashMap<>();
        for (ProcurementFacts.OrderLine l : lines(vendor)) by.computeIfAbsent(l.po(), k -> new ArrayList<>()).add(l);
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : by.entrySet()) {
            ProcurementFacts.OrderLine f = e.getValue().get(0);
            long value = e.getValue().stream().mapToLong(ProcurementFacts.OrderLine::value).sum();
            out.add(Data.mapOf("po", e.getKey(), "status", f.poStatus(), "orderDate", String.valueOf(f.orderDate()), "currency", f.currency(), "value", value, "lines", e.getValue().size()));
        }
        return out;
    }

    public Map<String, Object> orderDetail(Principal p, String po) {
        String vendor = vendorOnly(p).vendor();
        List<ProcurementFacts.OrderLine> ls = order(po, vendor);
        ProcurementFacts.OrderLine f = ls.get(0);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ProcurementFacts.OrderLine l : ls) rows.add(Data.mapOf("line", l.line(), "material", l.material(), "uom", l.uom(), "qty", BigDecimal.valueOf(l.qtyMilli(), 3), "unitPrice", l.unitPrice(), "value", l.value(),
                "deliveryDate", String.valueOf(l.deliveryDate()), "received", BigDecimal.valueOf(l.receivedMilli(), 3)));
        return Data.mapOf("po", po, "status", f.poStatus(), "orderDate", String.valueOf(f.orderDate()), "currency", f.currency(), "company", f.company(), "lines", rows,
                "acknowledgements", mine(SrcDocTypes.POACK, "po", po, vendor), "shipments", mine(SrcDocTypes.ASN, "po", po, vendor), "invoices", mine(SrcDocTypes.PORTALINV, "po", po, vendor));
    }

    private List<Doc> mine(String kind, String key, String value, String vendor) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : core().byField(kind, key, value)) if (vendor.equals(Data.str(d.data(), "vendor"))) out.add(d);
        return out;
    }

    @Transactional
    public Doc acknowledge(Principal p, String po, String response, String promisedDate, String note) {
        String vendor = vendorOnly(p).vendor();
        ProcurementFacts.OrderLine f = order(po, vendor).get(0);
        if (!Set.of("ACKNOWLEDGED", "DECLINED", "CHANGE_PROPOSED").contains(response)) throw new PlatformException.Invalid("The answer must be ACKNOWLEDGED, DECLINED or CHANGE_PROPOSED.");
        if ("CHANGE_PROPOSED".equals(response) && promisedDate == null) throw new PlatformException.Invalid("Give the delivery date you can promise.");
        if (promisedDate != null) SrcCore.date(promisedDate);
        Map<String, Object> d = Data.mapOf("po", po, "vendor", vendor, "response", response, "note", SrcCore.cut(note, 500));
        if (promisedDate != null) d.put("promisedDate", promisedDate);
        return core().insert(SrcDocTypes.POACK, "RECEIVED", f.company(), vendor, null, 0, d, p.username());
    }

    @Transactional
    public Doc ship(Principal p, String po, String shipDate, String expectedArrival, String carrier, String trackingRef, List<Map<String, Object>> lines) {
        String vendor = vendorOnly(p).vendor();
        List<ProcurementFacts.OrderLine> order = order(po, vendor);
        if (lines == null || lines.isEmpty()) throw new PlatformException.Invalid("List the order lines and quantities in the shipment.");
        SrcCore.date(shipDate);
        if (SrcCore.date(expectedArrival).isBefore(SrcCore.date(shipDate))) throw new PlatformException.Invalid("The arrival cannot be before the shipping date.");
        Map<Long, ProcurementFacts.OrderLine> byLine = new LinkedHashMap<>();
        order.forEach(l -> byLine.put(l.line(), l));
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> clean = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "poLine");
            ProcurementFacts.OrderLine ol = byLine.get(no);
            BigDecimal q = Data.dec(l, "qty");
            if (ol == null) { errors.add("The order has no line " + no + "."); continue; }
            if (q == null || q.signum() <= 0) { errors.add("Line " + no + ": the quantity must be above zero."); continue; }
            clean.add(Data.mapOf("poLine", no, "qty", q));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> d = Data.mapOf("po", po, "vendor", vendor, "shipDate", shipDate, "expectedArrival", expectedArrival, "carrier", carrier == null ? "" : SrcCore.cut(carrier, 80),
                "trackingRef", trackingRef == null ? "" : SrcCore.cut(trackingRef, 80), "lines", clean);
        return core().insert(SrcDocTypes.ASN, "SENT", order.get(0).company(), vendor, null, 0, d, p.username());
    }

    @Transactional
    public Doc invoice(Principal p, String po, String invoiceNumber, String invoiceDate, long amount, String note) {
        String vendor = vendorOnly(p).vendor();
        ProcurementFacts.OrderLine f = order(po, vendor).get(0);
        List<String> errors = new ArrayList<>();
        if (invoiceNumber == null || invoiceNumber.isBlank()) errors.add("Enter your invoice number.");
        if (amount <= 0) errors.add("The invoice total must be above zero.");
        if (invoiceDate == null) errors.add("Enter the invoice date."); else SrcCore.date(invoiceDate);
        for (Doc o : core().byField(SrcDocTypes.PORTALINV, "invoiceNumber", invoiceNumber)) if (vendor.equals(Data.str(o.data(), "vendor")) && !"REJECTED".equals(o.status())) errors.add("Invoice " + invoiceNumber + " was already submitted (" + o.number() + ").");
        long orderValue = lines(vendor).stream().filter(l -> l.po().equals(po)).mapToLong(ProcurementFacts.OrderLine::value).sum();
        if (amount > 0 && orderValue > 0 && amount > orderValue * 2) errors.add("The invoice total is more than twice the order value; check the amount.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> d = Data.mapOf("po", po, "vendor", vendor, "invoiceNumber", invoiceNumber, "invoiceDate", invoiceDate, "amount", amount, "currency", f.currency(), "note", SrcCore.cut(note, 500));
        return core().insert(SrcDocTypes.PORTALINV, "SUBMITTED", f.company(), vendor, f.currency(), amount, d, p.username());
    }

    /** SRC-046: an invoice or credit memo with lines. Every line must name an order line and stay within it; the total is computed from the lines and the tax typed on them. */
    @Transactional
    public Doc invoiceWithLines(Principal p, String po, String invoiceNumber, String invoiceDate, String docKind, String creditFor, String note, List<Map<String, Object>> lines, boolean enabled, long priceToleranceBp) {
        if (!enabled) throw new PlatformException.Conflict("Invoices with lines are not switched on (configuration src.portalinv.lines_enabled).");
        String vendor = vendorOnly(p).vendor();
        List<ProcurementFacts.OrderLine> order = order(po, vendor);
        boolean credit = "CREDIT_MEMO".equals(docKind);
        List<String> errors = new ArrayList<>();
        if (invoiceNumber == null || invoiceNumber.isBlank()) errors.add("Enter your document number.");
        if (invoiceDate == null) errors.add("Enter the document date."); else SrcCore.date(invoiceDate);
        if (lines == null || lines.isEmpty()) errors.add("List the order lines you are invoicing.");
        for (Doc o : core().byField(SrcDocTypes.PORTALINV, "invoiceNumber", invoiceNumber)) if (vendor.equals(Data.str(o.data(), "vendor")) && !"REJECTED".equals(o.status())) errors.add("Document " + invoiceNumber + " was already submitted (" + o.number() + ").");
        if (credit) {
            boolean found = false;
            for (Doc o : core().byField(SrcDocTypes.PORTALINV, "invoiceNumber", creditFor)) if (vendor.equals(Data.str(o.data(), "vendor")) && !"CREDIT_MEMO".equals(Data.str(o.data(), "docKind")) && !"REJECTED".equals(o.status())) found = true;
            if (!found) errors.add("A credit memo must name an invoice you submitted (creditFor).");
        }
        Map<Long, ProcurementFacts.OrderLine> byLine = new LinkedHashMap<>();
        order.forEach(l -> byLine.put(l.line(), l));
        Map<Long, Long> sum = new LinkedHashMap<>();
        List<Map<String, Object>> clean = new ArrayList<>();
        long net = 0, tax = 0;
        if (lines != null) for (Map<String, Object> l : lines) {
            ProcurementFacts.OrderLine ol = byLine.get(Data.lng(l, "poLine"));
            if (ol == null) { errors.add("Order line " + l.get("poLine") + " is not on order " + po + "."); continue; }
            long q = com.alphaxine.alphavyne.platform.common.records.Qty.milli(l, "qty"), price = Data.lng(l, "unitPrice"), t = l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
            if (q <= 0) errors.add("Line " + ol.line() + ": the quantity must be above zero.");
            if (price < 0 || t < 0) errors.add("Line " + ol.line() + ": amounts cannot be negative; use a credit memo to reverse.");
            long diff = Math.abs(price - ol.unitPrice()) * 10_000;
            if (ol.unitPrice() > 0 && diff > ol.unitPrice() * priceToleranceBp && !credit) errors.add("Line " + ol.line() + ": the unit price differs from the order price (" + ol.unitPrice() + ").");
            sum.merge(ol.line(), q, Long::sum);
            net += com.alphaxine.alphavyne.platform.common.records.Qty.value(q, price); tax += t;
            clean.add(Data.mapOf("poLine", ol.line(), "qty", com.alphaxine.alphavyne.platform.common.records.Qty.of(q), "unitPrice", price, "taxAmount", t));
        }
        if (!credit) sum.forEach((no, q) -> { ProcurementFacts.OrderLine ol = byLine.get(no); if (ol.invoicedMilli() + q > ol.receivedMilli() && ol.invoicedMilli() + q > ol.qtyMilli()) errors.add("Line " + no + ": more is invoiced than was ordered."); });
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        ProcurementFacts.OrderLine f = order.get(0);
        long total = net + tax;
        Map<String, Object> d = Data.mapOf("po", po, "vendor", vendor, "invoiceNumber", invoiceNumber, "invoiceDate", invoiceDate, "amount", total, "currency", f.currency(), "note", SrcCore.cut(note, 500), "docKind", credit ? "CREDIT_MEMO" : "INVOICE", "taxAmount", tax, "lines", clean);
        if (credit) d.put("creditFor", creditFor);
        return core().insert(SrcDocTypes.PORTALINV, "SUBMITTED", f.company(), vendor, f.currency(), total, d, p.username());
    }

    // ---- scorecard, queries -----------------------------------------------------------------------------------------------------------

    public Map<String, Object> scorecard(Principal p) {
        String vendor = vendorOnly(p).vendor();
        return kit.performance().latestScorecard(vendor).map(d -> Data.mapOf("period", Data.str(d.data(), "from") + " to " + Data.str(d.data(), "to"), "overall", d.data().get("overall"), "tier", Data.str(d.data(), "tier"),
                "otifBp", d.data().get("otifBp"), "qualityBp", d.data().get("qualityBp"), "responseBp", d.data().get("responseBp"))).orElse(Data.mapOf("overall", null));
    }

    public List<Doc> queries(Principal p) {
        String vendor = vendorOnly(p).vendor();
        return core().byField(SrcDocTypes.SUPQUERY, "vendor", vendor);
    }

    @Transactional
    public Doc raiseQuery(Principal p, String subject, String category, String relatedDoc, String text) {
        String vendor = vendorOnly(p).vendor();
        if (subject == null || subject.isBlank() || text == null || text.isBlank()) throw new PlatformException.Invalid("Enter a subject and a message.");
        String cat = "DISPUTE".equals(category) ? "DISPUTE" : "QUERY";
        Map<String, Object> d = Data.mapOf("subject", SrcCore.cut(subject, 120), "vendor", vendor, "category", cat, "relatedDoc", relatedDoc == null ? "" : SrcCore.cut(relatedDoc, 40), "text", SrcCore.cut(text, 2000),
                "messages", List.of(Data.mapOf("at", core().now().toString(), "by", p.username(), "side", "SUPPLIER", "text", SrcCore.cut(text, 2000))));
        return core().insert(SrcDocTypes.SUPQUERY, "OPEN", null, vendor, null, 0, d, p.username());
    }

    @Transactional
    public Doc replyQuery(Principal p, String number, String text) {
        String vendor = vendorOnly(p).vendor();
        Doc q = core().store().find(SrcDocTypes.SUPQUERY, number).filter(x -> vendor.equals(Data.str(x.data(), "vendor"))).orElseThrow(() -> new PlatformException.NotFound("Query " + number + " not found."));
        if ("CLOSED".equals(q.status())) throw new PlatformException.Conflict("Query " + number + " is closed.");
        if (text == null || text.isBlank()) throw new PlatformException.Invalid("Enter a message.");
        List<Map<String, Object>> msgs = ContractService.listOf(q, "messages");
        msgs.add(Data.mapOf("at", core().now().toString(), "by", p.username(), "side", "SUPPLIER", "text", SrcCore.cut(text, 2000)));
        Doc u = new Doc(q.id(), q.kind(), q.number(), q.companyCode(), "OPEN", q.partnerId(), q.docDate(), q.currency(), q.amount(), q.data(), q.createdBy(), q.createdAt(), q.updatedBy(), q.updatedAt(), q.version()).put("messages", msgs);
        return core().save(u, p.username());
    }

    // ---- applicants ------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> registration(Principal p) {
        Who w = who(p);
        if (w.registration() == null) throw new PlatformException.NotFound("There is no registration for this login.");
        Map<String, Object> c = kit.onboarding().checklist(w.registration());
        c.remove("complianceCheck");   // the buyer's screening result is not shown to the applicant
        c.remove("complianceRequired");
        return c;
    }

    @Transactional
    public Doc addDocument(Principal p, String docType, String reference, String issuedOn, String validTo) {
        Who w = who(p);
        if (w.registration() == null && w.vendor() == null) throw new PlatformException.Forbidden("No registration or vendor for this login.");
        Map<String, Object> h = Data.mapOf("docType", docType, "reference", reference);
        if (w.registration() != null && w.vendor() == null) h.put("registration", w.registration()); else h.put("vendor", w.vendor());
        if (issuedOn != null) h.put("issuedOn", issuedOn);
        if (validTo != null) h.put("validTo", validTo);
        return engine.create("src", SrcDocTypes.SUPDOC, h, List.of(), derived(p));
    }

    // ---- wave W4: supplier change requests and bid files from the portal (SRC-023, SRC-019) ----------------------------------------------------

    private Principal changePrincipal(Principal p) {
        java.util.Set<String> perms = new java.util.LinkedHashSet<>(ENGINE_PERMISSIONS);
        var t = com.alphaxine.alphavyne.src.api.SrcW3.docTypes().get(0);
        perms.add(t.readPermission()); perms.add(t.createPermission()); perms.add(t.updatePermission()); perms.add("src.supplier_change.submit");
        return new Principal(p.userId(), p.username(), p.displayName(), perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    /** A supplier asks for a change of its own profile, contact, bank or tax data: a change request for its own vendor, submitted at once. The buyer verifies and approves it; the master data is not changed here. */
    @Transactional
    public Doc raiseSupplierChange(Principal p, String changeKind, String fieldName, String currentValue, String proposedValue, String reason) {
        Who w = vendorOnly(p);
        if (fieldName == null || fieldName.isBlank() || proposedValue == null || proposedValue.isBlank()) throw new PlatformException.Invalid("Name the field and the new value.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("vendor", w.vendor()); h.put("changeKind", changeKind); h.put("fieldName", SrcCore.cut(fieldName, 120)); h.put("proposedValue", SrcCore.cut(proposedValue, 500));
        if (currentValue != null && !currentValue.isBlank()) h.put("currentValue", SrcCore.cut(currentValue, 500));
        if (reason != null && !reason.isBlank()) h.put("reason", SrcCore.cut(reason, 500));
        Principal ep = changePrincipal(p);
        Doc d = engine.create("src", com.alphaxine.alphavyne.src.api.SrcW3.SUPPLIER_CHANGE, h, null, ep);
        return engine.transition("src", com.alphaxine.alphavyne.src.api.SrcW3.SUPPLIER_CHANGE, d.number(), "submit", Map.of(), ep);
    }

    public List<Doc> mySupplierChanges(Principal p) { return core().byField(com.alphaxine.alphavyne.src.api.SrcW3.SUPPLIER_CHANGE, "vendor", vendorOnly(p).vendor()); }

    /** The number of the caller's own draft bid on an event (a file can be attached only to it); the caller must have saved a draft first. */
    public String draftBidNumber(Principal p, String event) {
        Who w = vendorOnly(p);
        event(event, w.vendor());
        Doc b = myBid(event, w.vendor());
        if (b == null) throw new PlatformException.Conflict("Save your bid as a draft first; then attach files to it.");
        if (!"DRAFT".equals(b.status())) throw new PlatformException.Conflict("Your bid " + b.number() + " is " + b.status() + "; files can be attached to a draft only.");
        return b.number();
    }

    /** The number of the caller's own bid on an event in any live status (to list its files). */
    public String myBidNumber(Principal p, String event) {
        Who w = vendorOnly(p);
        event(event, w.vendor());
        Doc b = myBid(event, w.vendor());
        return b == null ? null : b.number();
    }
}
