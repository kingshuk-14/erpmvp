package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.GstApi;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.fi.api.TaxApi;
import com.alphaxine.alphavyne.fi.api.TaxLines;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Service;

/**
 * Billing of delivered quantities (SALES_BILLING into the customer receivable), customer returns (goods back into stock at the cost they left at) and credit memos
 * (SALES_CREDIT_MEMO). Tax amounts are entered by the user; nothing is calculated (approval A-17).
 */
@Service
public class BillingService {
    public static final String SOURCE_BILL = "SD_BILLING", SOURCE_RETURN = "SD_RETURN", SOURCE_CM = "SD_CREDIT_MEMO";
    private final RecordStores stores;
    private final SalesOrderService orders;
    private final StockApi stock;
    private final PostingApi posting;
    private final ReceivablesApi receivables;
    private final DocumentLinks links;
    private final Clock clock;
    private final TaxApi taxApi;
    private final GstApi gst;
    private final FxSupport fx;

    public BillingService(RecordStores stores, SalesOrderService orders, StockApi stock, PostingApi posting, ReceivablesApi receivables, DocumentLinks links, Clock clock, TaxApi taxApi, GstApi gst, FxSupport fx) {
        this.gst = gst;
        this.fx = fx;
        this.taxApi = taxApi;
        this.stores = stores;
        this.orders = orders;
        this.stock = stock;
        this.posting = posting;
        this.receivables = receivables;
        this.links = links;
        this.clock = clock;
    }

    private SdW4Service w4;

    /** SD-060, SD-031: revenue dimensions of the posting (wave W4); optional, so that the service still builds without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW4(SdW4Service w4) { this.w4 = w4; }

    RecordStore store() { return stores.of("sd"); }

    private static Map<Long, Map<String, Object>> byNo(Doc d, String key) {
        Map<Long, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) m.put(Data.lng(l, key), l);
        return m;
    }

    /** Row-locks a document, applies the change to its lines and optional extra data, optionally sets the status, and saves. */
    Doc updateDoc(String kind, String number, String actor, String status, UnaryOperator<List<Map<String, Object>>> change, Map<String, Object> extra) {
        Doc d = store().findForUpdate(kind, number).orElseThrow(() -> new PlatformException.Invalid(kind + " " + number + " does not exist."));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (change != null) m.put("lines", change.apply(Data.lines(d.data())));
        if (extra != null) m.putAll(extra);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), status == null ? d.status() : status, d.partnerId(), d.docDate(), d.currency(), d.amount(), m, d.createdBy(), d.createdAt(), actor, at, d.version()))) {
            throw new PlatformException.Conflict(kind + " " + number + " was changed concurrently; retry.");
        }
        return store().find(kind, number).orElseThrow();
    }

    private static long sum(List<Map<String, Object>> lines, String key) { return lines.stream().mapToLong(l -> l.get(key) == null ? 0 : Data.lng(l, key)).sum(); }

    // ---- billing ----------------------------------------------------------------------------------------------------------------------------------

    Doc billingBeforeSave(Doc d) {
        Doc dl = store().find(SdDocTypes.DELIVERY, Data.str(d.data(), "delivery")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!"POSTED".equals(dl.status())) errors.add("Delivery " + dl.number() + " is " + dl.status() + "; only a delivery with posted goods issue can be billed.");
        if (!dl.companyCode().equals(d.companyCode())) errors.add("The company code must match the delivery (" + dl.companyCode() + ").");
        String b2Block = orders.b2Block(store().find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null), "billing");   // wave B2 (SD-056)
        if (b2Block != null) errors.add(b2Block);
        Map<Long, Map<String, Object>> dll = byNo(dl, "lineNo");
        Doc w1Order = store().find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null);   // SD-020: item-level billing blocks
        Map<Long, Map<String, Object>> w1Lines = w1Order == null ? Map.of() : byNo(w1Order, "lineNo");
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        long net = 0, tax = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "dlLine");
            Map<String, Object> dlLine = dll.get(no);
            if (dlLine == null) { errors.add("Delivery " + dl.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no)) errors.add("Delivery line " + no + " is on this billing document twice.");
            Map<String, Object> w1Line = w1Lines.get(Data.lng(dlLine, "soLine"));
            if (w1Line != null && Data.str(w1Line, "lineBillingBlock") != null) errors.add("Order line " + Data.lng(dlLine, "soLine") + " has a billing block (" + Data.str(w1Line, "lineBillingBlock") + "); release it first.");
            long qty = Qty.milli(l, "qty"), open = Data.lng(dlLine, "qtyMilli") - Data.lng(dlLine, "billedMilli");
            if (qty <= 0) errors.add("Delivery line " + no + ": quantity must be greater than zero.");
            else if (qty > open) errors.add("Delivery line " + no + ": " + Qty.text(qty) + " exceeds the delivered and not yet billed quantity " + Qty.text(open) + ".");
            long price = Data.lng(dlLine, "unitPrice"), value = SdExactPrice.of(dlLine, qty);
            l.put("material", dlLine.get("material")); l.put("uom", dlLine.get("uom")); l.put("unitPrice", price); l.put("qtyMilli", qty); l.put("netAmount", value); l.put("returnedMilli", 0L); SdExactPrice.carry(dlLine, l);
            net += value;
            out.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        // Tax engine (FI-008, SD-005): lines naming a tax code get their output tax from the configured rules; with the engine off (default) the typed amount is used and a tax code is refused.
        // GST determination (A-1303): behind tax.gst.enabled (default off); with it on, place of supply, tax lines and reverse charge come from the loaded GST configuration and replace typed values.
        Map<String, Object> gstHeader = null;
        if (gst.enabled(d.companyCode())) {
            gstHeader = gst.applyToDocument(new GstApi.Request(d.companyCode(), FiTax.OUTPUT, d.docDate(), dl.partnerId(), null, Data.bool(d.data(), "reverseCharge"), Data.str(d.data(), "placeOfSupply"), null, null, null, null),
                    out, "material", "netAmount", "sac", "hsn");
            for (Map<String, Object> l : out) if (Data.str(l, "sac") == null) l.put("sac", l.get("hsn"));
        } else taxApi.applyToLines(d.companyCode(), d.docDate(), FiTax.OUTPUT, out, "netAmount");
        for (Map<String, Object> l : out) tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
        if (gstHeader == null) {
            List<String> split = InvoiceTaxLayout.check(Data.str(d.data(), "taxLayout"), out);     // WP-10: the typed split must add up to the line tax; nothing is calculated
            if (!split.isEmpty()) throw new PlatformException.Invalid(split);
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (gstHeader != null) applyGstHeader(m, gstHeader);
        m.put("lines", out); m.put("customer", dl.partnerId()); m.put("salesOrder", Data.str(dl.data(), "salesOrder")); m.put("net", net); m.put("tax", tax);
        applyRate(m, d.companyCode(), dl.currency(), d.docDate(), Data.str(d.data(), "rate"), net + tax, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        // export supply facts are entered once on the order and carried to the invoice (the printed invoice shows them: WP-10)
        Doc so = store().find(SdDocTypes.ORDER, Data.str(dl.data(), "salesOrder")).orElse(null);
        if (so != null) for (String k : List.of("exportSupply", "lutRef")) if (m.get(k) == null && so.data().get(k) != null) m.put(k, so.data().get(k));
        List<String> exportErrors = exportSupplyErrors(m);                                  // A-781: an LUT export invoice carries no tax and names its LUT reference
        if (!exportErrors.isEmpty()) throw new PlatformException.Invalid(exportErrors);
        String payer = orders.payerFor(so, dl.partnerId());                                 // SD-005: with sd.partners.bill_to_payer on, the receivable is the payer's; off (default): the sold-to party's
        if (so != null) for (String k : List.of("shipTo", "billTo", "payer")) if (so.data().get(k) != null) m.put(k, so.data().get(k));
        return d.withData(m).withPartner(payer).withCurrency(dl.currency()).withAmount(net + tax);
    }

    /** The determination's header facts on the document: place of supply and layout replace the typed ones (a typed value that differs was already refused). */
    static void applyGstHeader(Map<String, Object> m, Map<String, Object> g) {
        m.put("gst", g);
        m.put("placeOfSupply", g.get("placeOfSupply"));
        String scope = String.valueOf(g.get("scope"));
        m.put("taxLayout", Data.bool(g, "reverseCharge") ? InvoiceTaxLayout.NONE : InvoiceTaxLayout.INTRA.equals(scope) ? InvoiceTaxLayout.INTRA : InvoiceTaxLayout.INTER.equals(scope) ? InvoiceTaxLayout.INTER : InvoiceTaxLayout.NONE);
        m.put("reverseCharge", Data.bool(g, "reverseCharge"));
    }

    /**
     * A-781: refusals for an export supply under LUT. (1) No tax of any kind may be on the document (tax amount, central, state or integrated tax on any line, or the header tax): a zero-rated
     * export with tax typed on it is a wrong return. (2) The LUT reference is mandatory. The LUT validity dates are deliberately NOT checked (the ARN is verified on the portal by Finance).
     * A document that is not an export supply is not touched.
     */
    public static List<String> exportSupplyErrors(Map<String, Object> data) {
        List<String> errors = new ArrayList<>();
        if (!Data.bool(data, "exportSupply")) return errors;
        long tax = data.get("tax") == null ? 0 : Data.lng(data, "tax");
        for (Map<String, Object> l : Data.lines(data)) for (String k : List.of("taxAmount", "cgstAmount", "sgstAmount", "igstAmount")) tax += l.get(k) == null ? 0 : Math.abs(Data.lng(l, k));
        if (tax > 0) errors.add("This is an export supply under LUT and must not carry tax: remove the tax amounts (tax, central, state, integrated) from the lines, or clear the export supply flag if tax is payable.");
        String lut = Data.str(data, "lutRef");
        if (lut == null || lut.isBlank()) errors.add("This is an export supply under LUT: the LUT reference (lutRef) is required.");
        return errors;
    }

    /** Document rate of a foreign-currency invoice (WP-06): the rate keyed on the document, else the master-data rate (type M) of its date; the ledger posts at it and the local value is kept. */
    private void applyRate(Map<String, Object> m, String company, String currency, LocalDate date, String typed, long gross, List<String> errors) {
        for (String k : List.of("docRate", "rateType", "rateSource", "rateDate", "amountLocal", "localCurrency")) m.remove(k);
        if (currency == null || !fx.foreign(company, currency)) return;
        if (!fx.enabled(company)) { errors.add("Foreign-currency documents are switched off (configuration sd.fx.enabled) for company code " + company + "."); return; }
        try {
            FxSupport.DocRate r = fx.resolve(company, currency, date, typed);
            m.put("docRate", r.rate().toPlainString()); m.put("rateType", "M"); m.put("rateSource", r.source()); m.put("rateDate", date.toString()); m.put("localCurrency", fx.local(company));
            m.put("amountLocal", fx.toLocal(company, currency, gross, r.rate()));
        } catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
    }

    private static java.math.BigDecimal rateOf(Doc d) { String r = Data.str(d.data(), "docRate"); return r == null ? null : new java.math.BigDecimal(r); }

    Doc onBillingTransition(Doc b, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> postBilling(b, by);
            case "cancel" -> cancelBilling(b, Data.str(params, "reason"), by);
            default -> b;
        };
    }

    private Doc postBilling(Doc b, Principal by) {
        String delivery = Data.str(b.data(), "delivery"), so = Data.str(b.data(), "salesOrder");
        List<String> exportErrors = exportSupplyErrors(b.data());                            // A-781, again at posting: nothing already saved may bypass the stop
        if (!exportErrors.isEmpty()) throw new PlatformException.Invalid(exportErrors);
        Doc dl = store().findForUpdate(SdDocTypes.DELIVERY, delivery).orElseThrow();
        Map<Long, Map<String, Object>> dll = byNo(dl, "lineNo");
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(b.data())) {
            Map<String, Object> x = dll.get(Data.lng(l, "dlLine"));
            long open = Data.lng(x, "qtyMilli") - Data.lng(x, "billedMilli");
            if (Qty.milli(l, "qty") > open) errors.add("Delivery line " + Data.lng(l, "dlLine") + ": only " + Qty.text(open) + " is still unbilled.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long net = Data.lng(b.data(), "net"), tax = Data.lng(b.data(), "tax");
        List<PostingRequest.Item> items = new ArrayList<>();
        items.add(new PostingRequest.Item("GROSS", net + tax)); items.add(new PostingRequest.Item("NET", net));
        List<PostingRequest.Item> taxItems = TaxLines.items(Data.lines(b.data()), "Output tax calculated from the configured rules");
        if (!taxItems.isEmpty()) items.addAll(taxItems); else if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
        PostingRequest billReq = new PostingRequest(BusinessEvents.SALES_BILLING, b.companyCode(), b.docDate(), b.currency(), "sd", SOURCE_BILL, b.number(), b.partnerId(),
                "Billing " + b.number() + " for delivery " + delivery, b.number(), Map.of(), items, List.of(new DocumentRef("SD_DELIVERY", delivery)), by.username(), rateOf(b));
        if (w4 != null) billReq = w4.billingDimensions(billReq, b, store().find(SdDocTypes.ORDER, so).orElse(null));   // SD-060, SD-031 (off: unchanged)
        PostingResult r = posting.post(billReq);
        updateDoc(SdDocTypes.DELIVERY, delivery, by.username(), null, ls -> {
            for (Map<String, Object> l : Data.lines(b.data())) for (Map<String, Object> x : ls) if (Data.lng(x, "lineNo") == Data.lng(l, "dlLine")) x.put("billedMilli", Data.lng(x, "billedMilli") + Qty.milli(l, "qty"));
            return ls;
        }, null);
        orders.updateOrder(so, by.username(), ls -> {
            for (Map<String, Object> l : Data.lines(b.data())) {
                long soLine = Data.lng(dll.get(Data.lng(l, "dlLine")), "soLine");
                for (Map<String, Object> ol : ls) if (Data.lng(ol, "lineNo") == soLine) ol.put("billedMilli", Data.lng(ol, "billedMilli") + Qty.milli(l, "qty"));
            }
            return ls;
        });
        links.link(new DocumentRef(DeliveryService.SOURCE, delivery), new DocumentRef(SOURCE_BILL, b.number()), DocumentLinks.Kind.FOLLOW_ON, b.companyCode(), by.username());
        Map<String, Object> data = new LinkedHashMap<>(b.data());
        data.put("fiDocument", r.documentId()); data.put("fiNumber", r.documentNumber());
        if (b.data().get("gst") instanceof Map<?, ?> g) gst.register(b.companyCode(), SOURCE_BILL, b.number(), r.documentNumber(), b.docDate(), 1, b.partnerId(), gstMap(g), Data.lines(b.data()));
        return b.withData(data);
    }

    private Doc cancelBilling(Doc b, String reason, Principal by) {
        String delivery = Data.str(b.data(), "delivery"), so = Data.str(b.data(), "salesOrder");
        for (Map<String, Object> l : Data.lines(b.data())) if (Data.lng(l, "returnedMilli") > 0) throw new PlatformException.Invalid("Goods were returned against line " + Data.lng(l, "lineNo") + "; cancel the credit memo and the return first.");
        long residual = receivables.residualOf(b.companyCode(), Data.str(b.data(), "fiNumber"));
        PostingResult r;
        try {
            r = posting.reverse(new ReversalRequest(b.companyCode(), Data.str(b.data(), "fiNumber"), b.docDate(), reason, "sd", by.username()));
        } catch (PlatformException.Invalid | PlatformException.Conflict e) {
            throw new PlatformException.Invalid("The invoice cannot be cancelled: " + e.getMessage() + (residual == 0 ? " (its receivable is already cleared by a payment or credit memo)" : ""));
        }
        Doc dl = store().findForUpdate(SdDocTypes.DELIVERY, delivery).orElseThrow();
        Map<Long, Map<String, Object>> dll = byNo(dl, "lineNo");
        updateDoc(SdDocTypes.DELIVERY, delivery, by.username(), null, ls -> {
            for (Map<String, Object> l : Data.lines(b.data())) for (Map<String, Object> x : ls) if (Data.lng(x, "lineNo") == Data.lng(l, "dlLine")) x.put("billedMilli", Data.lng(x, "billedMilli") - Qty.milli(l, "qty"));
            return ls;
        }, null);
        orders.updateOrder(so, by.username(), ls -> {
            for (Map<String, Object> l : Data.lines(b.data())) {
                long soLine = Data.lng(dll.get(Data.lng(l, "dlLine")), "soLine");
                for (Map<String, Object> ol : ls) if (Data.lng(ol, "lineNo") == soLine) ol.put("billedMilli", Data.lng(ol, "billedMilli") - Qty.milli(l, "qty"));
            }
            return ls;
        });
        if (b.data().get("gst") != null) gst.voidRegister(b.companyCode(), SOURCE_BILL, b.number(), b.docDate(), reason);
        return b.put("fiReversal", r.documentId()).put("cancelReason", reason);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> gstMap(Map<?, ?> g) { return (Map<String, Object>) g; }

    /** Payment status of a billing document: open amount of its receivable. */
    public Map<String, Object> paymentStatus(Doc b) {
        String fi = Data.str(b.data(), "fiNumber");
        Map<String, Object> m = new LinkedHashMap<>();
        if (fi == null || !"POSTED".equals(b.status())) { m.put("status", "NOT_POSTED"); return m; }
        long open = receivables.residualOf(b.companyCode(), fi);
        m.put("fiNumber", fi); m.put("amount", b.amount()); m.put("open", open); m.put("status", open == 0 ? "PAID" : open < b.amount() ? "PARTIALLY_PAID" : "OPEN");
        return m;
    }

    // ---- returns ------------------------------------------------------------------------------------------------------------------------------------

    Doc returnBeforeSave(Doc d) {
        Doc bl = store().find(SdDocTypes.BILLING, Data.str(d.data(), "billing")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!"POSTED".equals(bl.status())) errors.add("Billing document " + bl.number() + " is " + bl.status() + "; only a posted invoice can be returned against.");
        if (!bl.companyCode().equals(d.companyCode())) errors.add("The company code must match the billing document (" + bl.companyCode() + ").");
        Map<Long, Map<String, Object>> bll = byNo(bl, "lineNo");
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "billingLine");
            Map<String, Object> x = bll.get(no);
            if (x == null) { errors.add("Billing document " + bl.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no)) errors.add("Billing line " + no + " is on this return twice.");
            long qty = Qty.milli(l, "qty"), open = Data.lng(x, "qtyMilli") - Data.lng(x, "returnedMilli");
            if (qty <= 0) errors.add("Billing line " + no + ": quantity must be greater than zero.");
            else if (qty > open) errors.add("Billing line " + no + ": " + Qty.text(qty) + " exceeds what can still be returned (" + Qty.text(open) + ").");
            l.put("material", x.get("material")); l.put("uom", x.get("uom")); l.put("qtyMilli", qty);
            out.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("customer", bl.partnerId());
        return d.withData(m).withPartner(bl.partnerId()).withCurrency(bl.currency());
    }

    Doc onReturnTransition(Doc r, String action, Principal by) {
        if (!"receive".equals(action)) return r;
        String billing = Data.str(r.data(), "billing"), plant = Data.str(r.data(), "plant"), sloc = Data.str(r.data(), "storageLocation");
        Doc bl = store().findForUpdate(SdDocTypes.BILLING, billing).orElseThrow();
        Doc dl = store().find(SdDocTypes.DELIVERY, Data.str(bl.data(), "delivery")).orElseThrow();
        Map<Long, Map<String, Object>> bll = byNo(bl, "lineNo"), dll = byNo(dl, "lineNo");
        Map<String, Long> byClass = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(r.data())) {
            Map<String, Object> x = bll.get(Data.lng(l, "billingLine"));
            long qty = Qty.milli(l, "qty");
            if (qty > Data.lng(x, "qtyMilli") - Data.lng(x, "returnedMilli")) throw new PlatformException.Invalid("Billing line " + Data.lng(l, "billingLine") + ": the quantity was already returned elsewhere.");
            Map<String, Object> dlLine = dll.get(Data.lng(x, "dlLine"));
            if (Data.bool(dlLine, "nonStock")) { l.put("returnValue", 0L); lines.add(l); continue; }   // SD-018: a service or licence line never entered stock
            long cost = BigDecimal.valueOf(Data.lng(dlLine, "costValue")).multiply(BigDecimal.valueOf(qty)).divide(BigDecimal.valueOf(Data.lng(dlLine, "qtyMilli")), 0, RoundingMode.HALF_UP).longValueExact();
            StockApi.Moved m = stock.receive(Data.str(l, "material"), plant, sloc, qty, cost, "RETURN_DELIVERY", r.number(), by.username());
            l.put("returnValue", m.value());
            byClass.merge(m.valuationClass(), m.value(), Long::sum);
            lines.add(l);
        }
        Map<String, Object> data = new LinkedHashMap<>(r.data());
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Return to stock " + cls)); });
        if (!items.isEmpty()) {
            PostingResult pr = posting.post(new PostingRequest(BusinessEvents.GI_RETURN_DELIVERY, r.companyCode(), r.docDate(), orders.localCurrency(r.companyCode()),   // the goods return to stock at cost, in the company currency
                 "sd", SOURCE_RETURN, r.number(), null,
                    "Return " + r.number() + " of billing " + billing, billing, Map.of(), items, List.of(new DocumentRef("SD_BILLING", billing)), by.username()));
            data.put("fiDocument", pr.documentId()); data.put("fiNumber", pr.documentNumber());
        }
        updateDoc(SdDocTypes.BILLING, billing, by.username(), null, ls -> {
            for (Map<String, Object> l : Data.lines(r.data())) for (Map<String, Object> x : ls) if (Data.lng(x, "lineNo") == Data.lng(l, "billingLine")) x.put("returnedMilli", Data.lng(x, "returnedMilli") + Qty.milli(l, "qty"));
            return ls;
        }, null);
        links.link(new DocumentRef("SD_BILLING", billing), new DocumentRef(SOURCE_RETURN, r.number()), DocumentLinks.Kind.FOLLOW_ON, r.companyCode(), by.username());
        data.put("lines", lines);
        return r.withData(data);
    }

    // ---- credit memo -----------------------------------------------------------------------------------------------------------------------------------

    Doc creditBeforeSave(Doc d) {
        Doc rt = store().find(SdDocTypes.RETURN, Data.str(d.data(), "returnDoc")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!List.of("RECEIVED", "CREDITED").contains(rt.status())) errors.add("Return " + rt.number() + " is " + rt.status() + "; credit only returns whose goods were received.");
        if (!rt.companyCode().equals(d.companyCode())) errors.add("The company code must match the return (" + rt.companyCode() + ").");
        Doc bl = store().find(SdDocTypes.BILLING, Data.str(rt.data(), "billing")).orElseThrow();
        Map<Long, Map<String, Object>> bll = byNo(bl, "lineNo"), rl = byNo(rt, "billingLine");
        List<Map<String, Object>> out = new ArrayList<>();
        long net = 0, tax = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "billingLine");
            Map<String, Object> x = bll.get(no), ret = rl.get(no);
            if (x == null || ret == null) { errors.add("Billing line " + no + " is not on return " + rt.number() + "."); continue; }
            long qty = Qty.milli(l, "qty");
            if (qty <= 0 || qty > Data.lng(ret, "qtyMilli")) errors.add("Billing line " + no + ": the credited quantity must be between 0 and the returned " + Qty.text(Data.lng(ret, "qtyMilli")) + ".");
            long value = SdExactPrice.of(x, qty);
            l.put("material", x.get("material")); l.put("unitPrice", x.get("unitPrice")); l.put("qtyMilli", qty); l.put("netAmount", value); SdExactPrice.carry(x, l);
            net += value;
            out.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> gstHeader = null;
        if (gst.enabled(d.companyCode())) {
            // a credit memo is determined like the invoice it credits: same registration and scope, the rates valid on the invoice date
            Map<?, ?> og = bl.data().get("gst") instanceof Map<?, ?> g ? g : null;
            for (Map<String, Object> l : out) { Map<String, Object> x = bll.get(Data.lng(l, "billingLine")); if (x != null && l.get("sac") == null && x.get("sac") != null) l.put("sac", x.get("sac")); }
            gstHeader = gst.applyToDocument(new GstApi.Request(d.companyCode(), FiTax.OUTPUT, bl.docDate(), rt.partnerId(), null, og != null && Data.bool(gstMap(og), "reverseCharge"), null, null,
                    og == null ? null : Data.str(gstMap(og), "registration"), og == null ? null : Data.str(gstMap(og), "scope"), null), out, "material", "netAmount", "sac", "hsn");
        } else taxApi.applyToLines(d.companyCode(), d.docDate(), FiTax.OUTPUT, out, "netAmount");
        for (Map<String, Object> l : out) tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (gstHeader != null) m.put("gst", gstHeader);
        m.put("lines", out); m.put("customer", rt.partnerId()); m.put("billing", Data.str(rt.data(), "billing")); m.put("net", net); m.put("tax", tax);
        // a credit memo reverses the sale at the rate of the invoice it credits
        for (String k : List.of("docRate", "rateType", "rateSource", "rateDate", "localCurrency")) { if (bl.data().get(k) != null) m.put(k, bl.data().get(k)); else m.remove(k); }
        if (rateOf(bl) != null) m.put("amountLocal", fx.toLocal(d.companyCode(), rt.currency(), net + tax, rateOf(bl))); else m.remove("amountLocal");
        return d.withData(m).withPartner(rt.partnerId()).withCurrency(rt.currency()).withAmount(net + tax);
    }

    Doc onCreditTransition(Doc c, String action, Map<String, Object> params, Principal by) {
        String rt = Data.str(c.data(), "returnDoc");
        if ("post".equals(action)) {
            long net = Data.lng(c.data(), "net"), tax = Data.lng(c.data(), "tax");
            List<PostingRequest.Item> items = new ArrayList<>();
            items.add(new PostingRequest.Item("GROSS", net + tax)); items.add(new PostingRequest.Item("NET", net));
            List<PostingRequest.Item> taxItems = TaxLines.items(Data.lines(c.data()), "Output tax calculated from the configured rules");
            if (!taxItems.isEmpty()) items.addAll(taxItems); else if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
            PostingRequest cmReq = new PostingRequest(BusinessEvents.SALES_CREDIT_MEMO, c.companyCode(), c.docDate(), c.currency(), "sd", SOURCE_CM, c.number(), c.partnerId(),
                    "Credit memo " + c.number() + " for return " + rt, c.number(), Map.of(), items, List.of(new DocumentRef("SD_RETURN", rt)), by.username(), rateOf(c));
            if (w4 != null) cmReq = w4.billingDimensions(cmReq, c, store().find(SdDocTypes.BILLING, Data.str(c.data(), "billing")).flatMap(bl -> store().find(SdDocTypes.ORDER, String.valueOf(Data.str(bl.data(), "salesOrder")))).orElse(null));
            PostingResult r = posting.post(cmReq);
            if (c.data().get("gst") instanceof Map<?, ?> g) gst.register(c.companyCode(), SOURCE_CM, c.number(), r.documentNumber(), c.docDate(), -1, c.partnerId(), gstMap(g), Data.lines(c.data()));
            updateDoc(SdDocTypes.RETURN, rt, by.username(), "CREDITED", null, Map.of("creditMemo", c.number()));
            links.link(new DocumentRef(SOURCE_RETURN, rt), new DocumentRef(SOURCE_CM, c.number()), DocumentLinks.Kind.FOLLOW_ON, c.companyCode(), by.username());
            return c.put("fiDocument", r.documentId()).put("fiNumber", r.documentNumber());
        }
        if ("cancel".equals(action)) {
            PostingResult r = posting.reverse(new ReversalRequest(c.companyCode(), Data.str(c.data(), "fiNumber"), c.docDate(), Data.str(params, "reason"), "sd", by.username()));
            if (c.data().get("gst") != null) gst.voidRegister(c.companyCode(), SOURCE_CM, c.number(), c.docDate(), Data.str(params, "reason"));
            updateDoc(SdDocTypes.RETURN, rt, by.username(), "RECEIVED", null, Map.of("creditMemo", ""));
            return c.put("fiReversal", r.documentId());
        }
        return c;
    }
}
