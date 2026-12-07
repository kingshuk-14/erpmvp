package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.api.TaxApi;
import com.alphaxine.alphavyne.fi.api.TaxLines;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Invoice verification with a three-way match (purchase order, goods receipt, vendor invoice). The invoiced quantity may not exceed what was received and
 * not yet invoiced (plus the configured tolerance); the invoiced price is compared with the order price (tolerances from configuration). Within tolerance
 * the price difference is posted to the price-variance account; outside it the invoice cannot be posted and is blocked for review (no accounting posted),
 * and an authorised person (through the approval chain, if one is configured) can release it.
 */
@Service
public class InvoiceService {
    public static final String SOURCE_IV = "MM_IV";
    private final RecordStores stores;
    private final PostingApi posting;
    private final DocumentLinks links;
    private final PurchaseRules purchases;
    private final ConfigApi config;
    private final MasterDataDirectory master;
    private final TaxApi tax;

    public InvoiceService(RecordStores stores, PostingApi posting, DocumentLinks links, PurchaseRules purchases, ConfigApi config, MasterDataDirectory master, TaxApi tax) {
        this.tax = tax;
        this.stores = stores;
        this.posting = posting;
        this.links = links;
        this.purchases = purchases;
        this.config = config;
        this.master = master;
    }

    RecordStore store() { return stores.of("mm"); }

    public record Tolerances(long priceBp, long valueMinor, long qtyBp) {}

    public record LineMatch(long lineNo, long poLine, String material, long qtyMilli, long openQtyMilli, long poPrice, long invPrice, long poValue, long invValue, long priceVariance,
                            long allowedVariance, long tax, List<String> codes, List<String> messages) {}

    public record MatchResult(String invoice, String po, boolean clean, long net, long tax, long gross, long clearing, long variance, List<LineMatch> lines, List<String> exceptions, Tolerances tolerances) {}

    private static String money(long minor, int exp) {
        long f = (long) Math.pow(10, exp);
        return (minor < 0 ? "-" : "") + (Math.abs(minor) / f) + (exp > 0 ? "." + String.format("%0" + exp + "d", Math.abs(minor) % f) : "");
    }

    Tolerances tolerances(String company) {
        return new Tolerances(config.number(MmConfigKeys.PRICE_TOL, company), config.number(MmConfigKeys.VALUE_TOL, company), config.number(MmConfigKeys.QTY_TOL, company));
    }

    // ---- header checks (never blockable: the document itself is wrong) ------------------------------------------------------------------

    void headerChecks(Doc iv, Doc po) {
        List<String> errors = new ArrayList<>();
        if (!po.status().equals("RELEASED") && !po.status().equals("PARTIALLY_RECEIVED") && !po.status().equals("RECEIVED")) errors.add("Purchase order " + po.number() + " is " + po.status() + "; it cannot be invoiced.");
        if (!po.companyCode().equals(iv.companyCode())) errors.add("The company code must match the purchase order (" + po.companyCode() + ").");
        if (!Data.str(po.data(), "vendor").equals(Data.str(iv.data(), "vendor"))) errors.add("The vendor must match the purchase order (" + Data.str(po.data(), "vendor") + ").");
        if (!Data.str(po.data(), "currency").equals(iv.currency())) errors.add("The invoice currency must match the purchase order (" + Data.str(po.data(), "currency") + ").");
        for (Doc o : store().list(RecordStore.Query.of(MmDocTypes.IV).data("invoiceNumber", Data.str(iv.data(), "invoiceNumber")).limit(100))) {
            if (o.number().equals(iv.number()) || !Data.str(o.data(), "vendor").equals(Data.str(iv.data(), "vendor"))) continue;
            if (o.status().equals("POSTED") || o.status().equals("BLOCKED") || o.status().equals("DRAFT")) errors.add("Vendor invoice " + Data.str(iv.data(), "invoiceNumber") + " was already entered as " + o.number() + " (" + o.status() + "): duplicate invoice.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    Doc beforeSave(Doc d) {
        Doc po = store().find(MmDocTypes.PO, Data.str(d.data(), "po")).orElseThrow();
        List<String> errors = new ArrayList<>();
        Map<Long, Map<String, Object>> lines = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) lines.put(Data.lng(l, "lineNo"), l);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "poLine");
            Map<String, Object> pl = lines.get(no);
            if (pl == null) { errors.add("Purchase order " + po.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no)) errors.add("PO line " + no + " is invoiced twice on this document.");
            if (Qty.milli(l, "qty") <= 0) errors.add("PO line " + no + ": quantity must be greater than zero.");
            if (Data.lng(l, "unitPrice") <= 0) errors.add("PO line " + no + ": unit price must be greater than zero.");
            l.put("material", pl.get("material"));
            if (Data.str(l, "taxCode") != null) l.put("netAmount", Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitPrice")));
            out.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        // Tax engine (FI-008): lines that name a tax code get their tax from the configured rules; with the engine off (default) nothing changes and a tax code is refused.
        tax.applyToLines(d.companyCode(), LocalDate.parse(Data.str(d.data(), "docDate")), FiTax.INPUT, out, "netAmount");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out);
        return d.withData(m);
    }

    // ---- the match -------------------------------------------------------------------------------------------------------------------------

    /** Three-way match of a draft or blocked invoice against the current order, receipts and tolerances. Writes nothing. */
    public MatchResult match(Doc iv) {
        Doc po = store().find(MmDocTypes.PO, Data.str(iv.data(), "po")).orElseThrow(() -> new PlatformException.Invalid("Purchase order " + Data.str(iv.data(), "po") + " does not exist."));
        headerChecks(iv, po);
        Tolerances tol = tolerances(iv.companyCode());
        int exp = master.currencyMinorUnits(iv.currency()).orElse(2);
        Map<Long, Map<String, Object>> poLines = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) poLines.put(Data.lng(l, "lineNo"), l);
        List<LineMatch> out = new ArrayList<>();
        List<String> all = new ArrayList<>();
        long net = 0, tax = 0, clearing = 0;
        for (Map<String, Object> l : Data.lines(iv.data())) {
            long no = Data.lng(l, "lineNo"), pno = Data.lng(l, "poLine");
            Map<String, Object> pl = poLines.get(pno);
            long qty = Qty.milli(l, "qty"), invPrice = Data.lng(l, "unitPrice"), poPrice = Data.lng(pl, "unitPrice");
            long open = Data.lng(pl, "receivedMilli") - Data.lng(pl, "invoicedMilli");
            long invValue = Qty.value(qty, invPrice), poValue = Qty.value(qty, poPrice);
            long lineTax = l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
            List<String> codes = new ArrayList<>(), msgs = new ArrayList<>();
            String mat = Data.str(pl, "material");
            long allowedQty = open + (open > 0 ? open * tol.qtyBp() / 10_000 : 0);
            if (qty > allowedQty) {
                codes.add("QTY_EXCEEDS_RECEIPT");
                msgs.add("Line " + no + " (" + mat + "): invoiced " + Qty.text(qty) + " but only " + Qty.text(Math.max(0, open)) + " was received and not yet invoiced"
                        + (open <= 0 ? " (nothing to invoice: post the goods receipt first)" : "") + (tol.qtyBp() > 0 ? " (quantity tolerance " + tol.qtyBp() / 100.0 + "%)" : "") + ".");
            }
            long variance = invValue - poValue;
            long allowed = Math.max(tol.valueMinor(), poValue * tol.priceBp() / 10_000);
            if (Math.abs(variance) > allowed) {
                codes.add("PRICE_VARIANCE");
                msgs.add("Line " + no + " (" + mat + "): invoiced price " + money(invPrice, exp) + " against order price " + money(poPrice, exp) + " is a difference of " + money(variance, exp) + " on "
                        + Qty.text(qty) + " units; the tolerance allows " + money(allowed, exp) + " (price tolerance " + tol.priceBp() / 100.0 + "% of order value, absolute " + money(tol.valueMinor(), exp) + ").");
            }
            net += invValue; tax += lineTax; clearing += poValue;
            out.add(new LineMatch(no, pno, mat, qty, open, poPrice, invPrice, poValue, invValue, variance, allowed, lineTax, codes, msgs));
            all.addAll(msgs);
        }
        long gross = net + tax, entered = Data.lng(iv.data(), "grossAmount");
        if (gross != entered) throw new PlatformException.Invalid("The invoice total entered (" + money(entered, exp) + ") does not equal the lines plus tax (" + money(gross, exp) + "); correct the total, prices or tax amounts.");
        return new MatchResult(iv.number(), po.number(), all.isEmpty(), net, tax, gross, clearing, net - clearing, out, all, tol);
    }

    static Map<String, Object> toMap(MatchResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("invoice", r.invoice()); m.put("po", r.po()); m.put("clean", r.clean()); m.put("net", r.net()); m.put("tax", r.tax()); m.put("gross", r.gross()); m.put("clearing", r.clearing()); m.put("variance", r.variance());
        m.put("exceptions", new ArrayList<>(r.exceptions()));
        List<Object> lines = new ArrayList<>();
        for (LineMatch l : r.lines()) lines.add(Data.mapOf("lineNo", l.lineNo(), "poLine", l.poLine(), "material", l.material(), "qtyMilli", l.qtyMilli(), "openQtyMilli", l.openQtyMilli(), "poPrice", l.poPrice(), "invPrice", l.invPrice(),
                "poValue", l.poValue(), "invValue", l.invValue(), "priceVariance", l.priceVariance(), "allowedVariance", l.allowedVariance(), "tax", l.tax(), "codes", new ArrayList<>(l.codes()), "messages", new ArrayList<>(l.messages())));
        m.put("lines", lines);
        m.put("tolerances", Data.mapOf("priceBp", r.tolerances().priceBp(), "valueMinor", r.tolerances().valueMinor(), "qtyBp", r.tolerances().qtyBp()));
        return m;
    }

    // ---- transitions -------------------------------------------------------------------------------------------------------------------------------

    Doc onTransition(Doc iv, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(iv, false, by);
            case "release" -> post(iv, true, by);
            case "park" -> park(iv);
            case "cancel" -> cancel(iv, Data.str(params, "reason"), by);
            case "reject" -> iv.put("rejectReason", Data.str(params, "reason"));
            default -> iv;
        };
    }

    private Doc park(Doc iv) {
        MatchResult r = match(iv);
        if (r.clean()) throw new PlatformException.Invalid("The invoice matches the order and receipts; post it instead of blocking it.");
        return iv.put("match", toMap(r)).put("exceptions", new ArrayList<>(r.exceptions()));
    }

    private Doc post(Doc iv, boolean override, Principal by) {
        String poNo = Data.str(iv.data(), "po");
        store().findForUpdate(MmDocTypes.PO, poNo);
        MatchResult r = match(iv);
        if (!r.clean() && !override) {
            List<String> e = new ArrayList<>(r.exceptions());
            e.add("The invoice cannot be posted until the differences are resolved. Use 'Block for review' to hold it for release, or correct it.");
            throw new PlatformException.Invalid(e);
        }
        List<PostingRequest.Item> items = new ArrayList<>();
        if (r.clearing() > 0) items.add(new PostingRequest.Item("NET", r.clearing(), Map.of(), "GR/IR clearing at order price"));
        List<PostingRequest.Item> taxItems = TaxLines.items(Data.lines(iv.data()), "Input tax calculated from the configured rules");
        if (!taxItems.isEmpty()) items.addAll(taxItems);
        else if (r.tax() > 0) items.add(new PostingRequest.Item("TAX", r.tax(), Map.of(), "Input tax as printed on the invoice"));
        items.add(new PostingRequest.Item("GROSS", r.gross()));
        if (r.variance() > 0) items.add(new PostingRequest.Item("VAR_DR", r.variance(), Map.of(), "Invoice price above order price"));
        if (r.variance() < 0) items.add(new PostingRequest.Item("VAR_CR", -r.variance(), Map.of(), "Invoice price below order price"));
        PostingResult p = posting.post(new PostingRequest(BusinessEvents.INVOICE_RECEIPT, iv.companyCode(), LocalDate.parse(Data.str(iv.data(), "docDate")), iv.currency(), "mm", SOURCE_IV, iv.number(),
                Data.str(iv.data(), "vendor"), "Vendor invoice " + Data.str(iv.data(), "invoiceNumber"), Data.str(iv.data(), "invoiceNumber"), Map.of(), items, List.of(new DocumentRef("MM_PO", poNo)), by.username()));
        purchases.updateOrder(poNo, by.username(), pls -> {
            for (Map<String, Object> l : Data.lines(iv.data())) for (Map<String, Object> pl : pls) if (Data.lng(pl, "lineNo") == Data.lng(l, "poLine")) pl.put("invoicedMilli", Data.lng(pl, "invoicedMilli") + Qty.milli(l, "qty"));
            return pls;
        });
        links.link(new DocumentRef("MM_PO", poNo), new DocumentRef(SOURCE_IV, iv.number()), DocumentLinks.Kind.FOLLOW_ON, iv.companyCode(), by.username());
        Doc out = iv.put("match", toMap(r)).put("fiDocument", p.documentId()).put("fiNumber", p.documentNumber());
        if (override && !r.clean()) out = out.put("releasedBy", by.username());
        return out;
    }

    private Doc cancel(Doc iv, String reason, Principal by) {
        String poNo = Data.str(iv.data(), "po");
        store().findForUpdate(MmDocTypes.PO, poNo);
        PostingResult r = posting.reverse(new ReversalRequest(iv.companyCode(), Data.str(iv.data(), "fiNumber"), LocalDate.parse(Data.str(iv.data(), "docDate")), reason, "mm", by.username()));
        purchases.updateOrder(poNo, by.username(), pls -> {
            for (Map<String, Object> l : Data.lines(iv.data())) for (Map<String, Object> pl : pls) if (Data.lng(pl, "lineNo") == Data.lng(l, "poLine")) pl.put("invoicedMilli", Data.lng(pl, "invoicedMilli") - Qty.milli(l, "qty"));
            return pls;
        });
        return iv.put("fiReversal", r.documentId()).put("cancelReason", reason);
    }

    /** The stored result for a posted or blocked invoice; a fresh match for a draft. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> view(Doc iv) {
        if (iv.status().equals("DRAFT") || iv.status().equals("BLOCKED")) return toMap(match(iv));
        Object m = iv.data().get("match");
        return m instanceof Map<?, ?> mm ? (Map<String, Object>) mm : Map.of();
    }
}
