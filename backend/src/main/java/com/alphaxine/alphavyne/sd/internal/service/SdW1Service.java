package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Wave W1 Sales rules (SD-001, 003, 006, 007, 008, 010, 013, 017, 020, 021, 022, 079, 081). Every rule is behind its own switch (all off) and every number it reads comes from reference data the company loads; the
 * service holds no policy of its own. Called from the quotation and order hooks, so a quotation or order is checked on save and on its confirm, cancel or send action.
 */
@Service
public class SdW1Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final java.util.function.Supplier<DocEngine> engine;

    @Autowired
    public SdW1Service(RecordStores stores, ConfigApi config, @Lazy DocEngine engine) { this(stores, config, (java.util.function.Supplier<DocEngine>) () -> engine); }

    public SdW1Service(RecordStores stores, ConfigApi config, java.util.function.Supplier<DocEngine> engine) { this.stores = stores; this.config = config; this.engine = engine; }

    RecordStore store() { return stores.of("sd"); }

    private Doc ref(String kind, String code) { return code == null ? null : store().find("ref." + kind, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    private static List<String> csv(String s) {
        if (s == null || s.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String p : s.split(",")) if (!p.isBlank()) out.add(p.trim().toUpperCase(Locale.ROOT));
        return out;
    }

    private String cfgStr(String key, String co) { String v = config.string(key, co); return v == null ? "" : v; }

    private static boolean blank(Object v) { return v == null || (v instanceof String s && s.isBlank()); }

    // ---- header: sales area, document type, customer defaults, texts, minimum quantities, line blocks -------------------------------------------

    public Doc beforeSave(Doc d, Principal by, boolean creating, boolean quotation) {
        String co = d.companyCode();
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<String> errors = new ArrayList<>();
        String customer = Data.str(m, "customer");
        Doc cs = config.bool(SdW1.CFG_CUSTOMER_DEFAULTS, co) || config.bool(SdW1.CFG_SALES_AREA, co) ? ref(SdW1.CUSTOMER_SALES, customer) : null;
        // document type (SD-017)
        Doc dt = null;
        if (config.bool(SdW1.CFG_DOC_TYPES, co)) {
            String type = Data.str(m, "orderType");
            if (type == null && !cfgStr(SdW1.CFG_DOC_TYPE_DEFAULT, co).isBlank()) { type = cfgStr(SdW1.CFG_DOC_TYPE_DEFAULT, co).trim().toUpperCase(Locale.ROOT); m.put("orderType", type); }
            if (type == null) { if (config.bool(SdW1.CFG_DOC_TYPE_REQUIRED, co)) errors.add("Name a sales document type (sd.doctypes.required is on)."); }
            else {
                dt = ref(SdW1.SALES_DOC_TYPE, type);
                if (dt == null) errors.add("Sales document type " + type + " does not exist or is not active.");
                else if (!(quotation ? "QUOTATION" : "ORDER").equals(Data.str(dt.data(), "docKind"))) errors.add("Sales document type " + type + " is for " + Data.str(dt.data(), "docKind") + ".");
                else {
                    if (blank(m.get("paymentTerms")) && Data.str(dt.data(), "defaultPaymentTerms") != null) m.put("paymentTerms", Data.str(dt.data(), "defaultPaymentTerms"));
                    if (blank(m.get("termsText")) && Data.str(dt.data(), "termsText") != null) m.put("termsText", Data.str(dt.data(), "termsText"));
                    if (quotation && blank(m.get("validUntil")) && Data.lng(dt.data(), "validDays") > 0 && Data.str(m, "docDate") != null) m.put("validUntil", LocalDate.parse(Data.str(m, "docDate")).plusDays(Data.lng(dt.data(), "validDays")).toString());
                    if (!quotation && Data.bool(dt.data(), "requireCustomerPO") && blank(m.get("customerPO"))) errors.add("The customer's purchase order is required for sales document type " + type + ".");
                    if (!quotation && Data.bool(dt.data(), "requireRequestedDate") && blank(m.get("requestedDate"))) errors.add("A requested delivery date is required for sales document type " + type + ".");
                    if (Data.bool(dt.data(), "requireSalesArea") && blank(m.get("salesArea"))) errors.add("A sales area is required for sales document type " + type + ".");
                }
            }
        }
        // sales area (SD-010)
        if (config.bool(SdW1.CFG_SALES_AREA, co)) {
            String area = Data.str(m, "salesArea");
            if (area == null) { if (config.bool(SdW1.CFG_SALES_AREA_REQUIRED, co)) errors.add("Name a sales area (sd.salesarea.required is on)."); }
            else {
                if (ref(SdW1.SALES_AREA, area) == null) errors.add("Sales area " + area + " does not exist or is not active.");
                else if (cs != null && !csv(Data.str(cs.data(), "salesAreas")).isEmpty() && !csv(Data.str(cs.data(), "salesAreas")).contains(area.toUpperCase(Locale.ROOT))) errors.add("Customer " + customer + " is not set up for sales area " + area + " (customer sales data).");
            }
        }
        // customer defaults and texts (SD-001, SD-003, SD-021)
        if (config.bool(SdW1.CFG_CUSTOMER_DEFAULTS, co) && cs != null) {
            if (blank(m.get("paymentTerms")) && Data.str(cs.data(), "paymentTerms") != null) m.put("paymentTerms", Data.str(cs.data(), "paymentTerms"));
            if (blank(m.get("incoterm")) && Data.str(cs.data(), "incoterm") != null) m.put("incoterm", Data.str(cs.data(), "incoterm"));
            if (blank(m.get("termsText")) && Data.str(cs.data(), "termsText") != null) m.put("termsText", Data.str(cs.data(), "termsText"));
        }
        if (config.bool(SdW1.CFG_TEXTS, co)) {
            String code = Data.str(m, "termsText");
            if (code != null && code.length() <= 40 && code.equals(code.toUpperCase(Locale.ROOT)) && !code.contains(" ")) {   // a standard text code is replaced by its body once, at save
                Doc t = ref(SdW1.SD_TEXT, code);
                if (t != null) m.put("termsText", Data.str(t.data(), "body"));
            }
        } else { m.remove("headerText"); }
        // lines
        boolean custmat = config.bool(SdW1.CFG_CUSTMAT, co), minQty = config.bool(SdW1.CFG_MIN_QTY, co), lineBlocks = config.bool(SdW1.CFG_LINE_BLOCKS, co);
        List<Map<String, Object>> lines = Data.lines(m);
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo");
            String mat = Data.str(l, "material");
            Doc cm = custmat && mat != null && customer != null ? customerMaterial(customer, mat) : null;
            if (cm != null && blank(l.get("customerMaterial"))) l.put("customerMaterial", Data.str(cm.data(), "customerMaterial"));
            if (minQty && mat != null && l.get("qty") != null) {
                long q = Qty.milli(l, "qty"), need = 0;
                Doc ms = ref(SdW1.MATSALES, mat);
                if (ms != null && ms.data().get("minOrderQty") != null) need = Math.max(need, Qty.milli(ms.data(), "minOrderQty"));
                if (cm != null && cm.data().get("minQty") != null) need = Math.max(need, Qty.milli(cm.data(), "minQty"));
                if (need > 0 && q < need) errors.add("Line " + no + ": " + Qty.text(q) + " is below the smallest order quantity " + Qty.text(need) + " for " + mat + ".");
            }
            for (String[] f : new String[][] {{"rejectionReason", "REJECTION"}, {"lineBillingBlock", "BILLING_BLOCK"}, {"lineDeliveryBlock", "DELIVERY_BLOCK"}}) {
                String code = Data.str(l, f[0]);
                if (code == null) continue;
                if (!lineBlocks) { errors.add("Line " + no + ": item-level rejection and blocks are not switched on (" + SdW1.CFG_LINE_BLOCKS + ")."); continue; }
                if (quotation) { errors.add("Line " + no + ": a rejection or block applies to a sales order line."); continue; }
                Doc r = store().find("ref." + com.alphaxine.alphavyne.sd.api.SdB2.REASON, code.trim().toUpperCase(Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
                if (r == null || !f[1].equals(Data.str(r.data(), "reasonKind"))) errors.add("Line " + no + ": " + f[0] + " " + code + " is not an active reason of kind " + f[1] + ".");
                else l.put(f[0], r.number());
            }
            if (!blank(l.get("rejectionReason")) && d.data().get("docRate") != null && !config.bool(com.alphaxine.alphavyne.sd.api.SdW3.CFG_FX_REJECT, co)) errors.add("Line " + no + ": a line of a foreign-currency order cannot be rejected here; cancel the order or change it instead.");
        }
        long hdr = m.get("headerDiscountBp") == null ? 0 : Data.lng(m, "headerDiscountBp");
        for (Map<String, Object> l : lines) { if (hdr > 0) l.put("headerDiscountBp", hdr); else l.remove("headerDiscountBp"); }
        m.put("lines", lines);
        // incompletion (SD-022)
        if (config.bool(SdW1.CFG_INCOMPLETION, co)) {
            List<String> save = missing(m, quotation, "SAVE"), later = missing(m, quotation, "SEND_OR_CONFIRM");
            if (!save.isEmpty()) errors.addAll(save);
            if (later.isEmpty()) m.remove("incompleteFields"); else m.put("incompleteFields", String.join("; ", later));
        } else m.remove("incompleteFields");
        // header discount needs its switch and the manual-condition permission
        if (m.get("headerDiscountBp") != null) {
            long bp = Data.lng(m, "headerDiscountBp");
            if (!config.bool(SdW1.CFG_HEADER_DISCOUNT, co)) errors.add("A header discount is not switched on (" + SdW1.CFG_HEADER_DISCOUNT + ").");
            else if (bp < 0 || bp > 10_000) errors.add("The header discount is 0 to 10000 basis points.");
            else if (by != null && bp > 0 && !by.has(com.alphaxine.alphavyne.sd.api.SdB2.P_MANUAL)) throw new PlatformException.Forbidden("A header discount needs the permission " + com.alphaxine.alphavyne.sd.api.SdB2.P_MANUAL + ".");
            else if (bp > 0) { long max = config.number(com.alphaxine.alphavyne.sd.api.SdB2.CFG_MANUAL_MAX_DISCOUNT_BP, null); if (max > 0 && bp > max) errors.add("A header discount of " + bp + " basis points exceeds the limit of " + max + " (" + com.alphaxine.alphavyne.sd.api.SdB2.CFG_MANUAL_MAX_DISCOUNT_BP + ")."); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (creating) authorize(d.withData(m), quotation ? "QUOTATION" : "ORDER", "CREATE", by);
        return d.withData(m);
    }

    private Doc customerMaterial(String customer, String material) {
        for (Doc c : store().list(RecordStore.Query.of("ref." + SdW1.CUSTMAT).status("ACTIVE").limit(10_000)))
            if (customer.equals(Data.str(c.data(), "customer")) && material.equals(Data.str(c.data(), "material"))) return c;
        return null;
    }

    /** The incompletion rules of {@code stage} that the document breaks, as messages. */
    List<String> missing(Map<String, Object> data, boolean quotation, String stage) {
        List<String> out = new ArrayList<>();
        String type = Data.str(data, "orderType");
        for (Doc r : store().list(RecordStore.Query.of("ref." + SdW1.INCOMPLETION).status("ACTIVE").limit(1000))) {
            if (!(quotation ? "QUOTATION" : "ORDER").equals(Data.str(r.data(), "docKind")) || !stage.equals(Data.str(r.data(), "stage"))) continue;
            String only = Data.str(r.data(), "orderType");
            if (only != null && !only.equalsIgnoreCase(type == null ? "" : type)) continue;
            String f = Data.str(r.data(), "field");
            String msg = Data.str(r.data(), "message");
            if (f.startsWith("line:")) {
                String lf = f.substring(5);
                int i = 0;
                for (Map<String, Object> l : Data.lines(data)) { i++; if (blank(l.get(lf))) out.add(msg != null ? msg : "Line " + i + ": " + lf + " is missing."); }
            } else if (blank(data.get(f))) out.add(msg != null ? msg : f + " is missing.");
        }
        return out;
    }

    // ---- authorisation and separation of duties (SD-081) ---------------------------------------------------------------------------------------

    void authorize(Doc d, String docKind, String activity, Principal by) {
        String co = d.companyCode();
        if (!config.bool(SdW1.CFG_AUTH, co) || by == null || by.has(SdW1.P_AUTH_ALL)) return;
        String area = Data.str(d.data(), "salesArea"), type = Data.str(d.data(), "orderType");
        for (Doc r : store().list(RecordStore.Query.of("ref." + SdW1.SD_AUTH).status("ACTIVE").limit(10_000))) {
            if (!by.username().equalsIgnoreCase(Data.str(r.data(), "user"))) continue;
            List<String> areas = csv(Data.str(r.data(), "salesAreas")), types = csv(Data.str(r.data(), "docTypes")), acts = csv(Data.str(r.data(), "activities"));
            if (!(areas.contains("*") || (area != null && areas.contains(area.toUpperCase(Locale.ROOT))))) continue;
            if (!(types.contains("*") || (type != null && types.contains(type.toUpperCase(Locale.ROOT))))) continue;
            if (!(acts.contains("ANY") || acts.contains(activity))) continue;
            if ("CONFIRM".equals(activity) && r.data().get("maxValue") != null && Data.lng(r.data(), "maxValue") > 0 && d.amount() > Data.lng(r.data(), "maxValue")) continue;
            return;
        }
        throw new PlatformException.Forbidden("You are not authorised to " + activity.toLowerCase(Locale.ROOT) + " a " + docKind.toLowerCase(Locale.ROOT) + (area == null ? "" : " of sales area " + area) + (type == null ? "" : " and type " + type) + (activity.equals("CONFIRM") ? " of this value" : "") + " (sales authorisations).");
    }

    /** Checks of a quotation or order action: authorisation, separation of duties and the SEND_OR_CONFIRM incompletion rules. Throws; returns nothing. */
    public void beforeTransition(Doc d, String action, Principal by, boolean quotation) {
        String co = d.companyCode();
        String act = switch (action) { case "confirm" -> "CONFIRM"; case "send" -> "CONFIRM"; case "cancel" -> "CANCEL"; default -> null; };
        if (act == null) return;
        authorize(d, quotation ? "QUOTATION" : "ORDER", act, by);
        if (!quotation && "confirm".equals(action) && config.bool(SdW1.CFG_SOD, co) && by != null && d.createdBy() != null && d.createdBy().equalsIgnoreCase(by.username())
                && d.amount() >= config.number(SdW1.CFG_SOD_MIN, co)) throw new PlatformException.Forbidden("Separation of duties: the user who created order " + d.number() + " cannot confirm it (" + SdW1.CFG_SOD + " is on).");
        if (config.bool(SdW1.CFG_INCOMPLETION, co) && ("confirm".equals(action) || "send".equals(action))) {
            List<String> why = missing(d.data(), quotation, "SEND_OR_CONFIRM");
            if (!why.isEmpty()) throw new PlatformException.Invalid(why);
        }
    }

    // ---- inquiries (SD-013) ------------------------------------------------------------------------------------------------------------------------

    /** Makes a draft quotation from an open inquiry and records it on the inquiry. */
    public Map<String, Object> quoteFromInquiry(String number, String company, String plant, String currency, String validUntil, Principal by) {
        DocEngine e = engine.get();
        Doc iq = e.get("sd", SdW1.INQUIRY, number, by);
        if (!"OPEN".equals(iq.status())) throw new PlatformException.Invalid("Inquiry " + number + " is " + iq.status() + "; only an open inquiry can be quoted.");
        if (Data.lines(iq.data()).isEmpty()) throw new PlatformException.Invalid("Inquiry " + number + " has no lines to quote.");
        String ccy = currency;
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", company); h.put("customer", Data.str(iq.data(), "customer")); h.put("plant", plant); h.put("docDate", LocalDate.now().toString());
        h.put("currency", ccy);
        if (validUntil != null) h.put("validUntil", validUntil);
        if (Data.str(iq.data(), "opportunity") != null) h.put("opportunity", Data.str(iq.data(), "opportunity"));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(iq.data())) {
            if (blank(l.get("material"))) throw new PlatformException.Invalid("Inquiry line " + Data.lng(l, "lineNo") + " names no material; add one before quoting.");
            Map<String, Object> q = new LinkedHashMap<>(); q.put("material", l.get("material")); q.put("qty", l.get("qty")); q.put("uom", l.get("uom")); lines.add(q);
        }
        Doc q = e.create("sd", SdDocTypes.QUOTATION, h, lines, by);
        e.transition("sd", SdW1.INQUIRY, number, "mark_quoted", Map.of("quotation", q.number()), by);
        e.follow(iq, SdDocTypes.QUOTATION, q.number(), iq.companyCode(), by.username());
        return Data.mapOf("inquiry", number, "quotation", q.number());
    }

    // ---- customer hierarchy (SD-006) ------------------------------------------------------------------------------------------------------------------

    /** The customer that holds the credit account of {@code customer}: the topmost ancestor (cycles refused by stopping), or the customer itself. */
    public String creditAccount(String customer) {
        Set<String> seen = new HashSet<>();
        String cur = customer;
        while (seen.add(cur)) {
            Doc cs = ref(SdW1.CUSTOMER_SALES, cur);
            String p = cs == null ? null : Data.str(cs.data(), "parentCustomer");
            if (p == null || p.equals(cur)) return cur;
            cur = p;
        }
        return customer;
    }

    /** The customer and every customer below it in the hierarchy. */
    public List<String> members(String account) {
        Map<String, List<String>> children = new LinkedHashMap<>();
        for (Doc cs : store().list(RecordStore.Query.of("ref." + SdW1.CUSTOMER_SALES).status("ACTIVE").limit(100_000))) {
            String p = Data.str(cs.data(), "parentCustomer");
            if (p != null) children.computeIfAbsent(p, k -> new ArrayList<>()).add(cs.number());
        }
        List<String> out = new ArrayList<>(List.of(account));
        for (int i = 0; i < out.size(); i++) for (String c : children.getOrDefault(out.get(i), List.of())) if (!out.contains(c)) out.add(c);
        return out;
    }

    public boolean hierarchyOn(String company) { return config.bool(SdW1.CFG_HIERARCHY, company); }

    // ---- reports (SD-079, SD-010, SD-022) ----------------------------------------------------------------------------------------------------------------

    /** Margin of posted billing: revenue less the cost value stamped on the delivery line at goods issue (pro rata), grouped by CUSTOMER, MATERIAL, SALES_AREA or MONTH. Billing in another currency is counted, not mixed in. */
    public Map<String, Object> margin(String company, String by, LocalDate from, LocalDate to, String localCurrency) {
        if (!List.of("CUSTOMER", "MATERIAL", "SALES_AREA", "MONTH").contains(by)) throw new PlatformException.Invalid("Group by CUSTOMER, MATERIAL, SALES_AREA or MONTH.");
        Map<String, long[]> groups = new java.util.TreeMap<>();
        Map<String, Doc> dlCache = new LinkedHashMap<>(), soCache = new LinkedHashMap<>();
        long skipped = 0;
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).status("POSTED").limit(100_000))) {
            if (b.docDate() == null || (from != null && b.docDate().isBefore(from)) || (to != null && b.docDate().isAfter(to))) continue;
            if (localCurrency != null && !localCurrency.equals(b.currency())) { skipped++; continue; }
            String dn = Data.str(b.data(), "delivery");
            Doc dl = dn == null ? null : dlCache.computeIfAbsent(dn, k -> store().find(SdDocTypes.DELIVERY, k).orElse(null));
            Doc so = dl == null ? null : soCache.computeIfAbsent(Data.str(dl.data(), "salesOrder"), k -> store().find(SdDocTypes.ORDER, k).orElse(null));
            Map<Long, Map<String, Object>> dll = new LinkedHashMap<>();
            if (dl != null) for (Map<String, Object> l : Data.lines(dl.data())) dll.put(Data.lng(l, "lineNo"), l);
            for (Map<String, Object> l : Data.lines(b.data())) {
                String key = switch (by) { case "CUSTOMER" -> String.valueOf(b.partnerId()); case "MATERIAL" -> String.valueOf(Data.str(l, "material")); case "SALES_AREA" -> so == null || Data.str(so.data(), "salesArea") == null ? "(none)" : Data.str(so.data(), "salesArea"); default -> b.docDate().toString().substring(0, 7); };
                Map<String, Object> dlLine = dll.get(Data.lng(l, "dlLine"));
                long cost = 0;
                if (dlLine != null && Data.lng(dlLine, "qtyMilli") > 0) cost = Math.round(Data.lng(dlLine, "costValue") * (double) Data.lng(l, "qtyMilli") / Data.lng(dlLine, "qtyMilli"));
                long[] g = groups.computeIfAbsent(key, k -> new long[3]);
                g[0] += Data.lng(l, "netAmount"); g[1] += cost; g[2] += Data.lng(l, "qtyMilli");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long rev = 0, cost = 0;
        for (var en : groups.entrySet()) {
            long[] g = en.getValue();
            rows.add(Data.mapOf("key", en.getKey(), "revenue", g[0], "cost", g[1], "margin", g[0] - g[1], "marginBp", g[0] == 0 ? 0L : Math.round((g[0] - g[1]) * 10_000.0 / g[0]), "qtyMilli", g[2]));
            rev += g[0]; cost += g[1];
        }
        if (!"MONTH".equals(by)) rows.sort(java.util.Comparator.<Map<String, Object>, Long>comparing(r -> (Long) r.get("margin")).reversed());
        return Data.mapOf("by", by, "rows", rows, "revenue", rev, "cost", cost, "margin", rev - cost, "otherCurrencyDocuments", skipped);
    }

    /** Sales orders and quotations that are incomplete under the SEND_OR_CONFIRM rules: number, what is missing. */
    public List<Map<String, Object>> incomplete(String company) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String kind : new String[] {SdDocTypes.QUOTATION, SdDocTypes.ORDER}) {
            boolean quotation = SdDocTypes.QUOTATION.equals(kind);
            for (Doc d : store().list(RecordStore.Query.of(kind).company(company).status("DRAFT").limit(10_000))) {
                List<String> why = missing(d.data(), quotation, "SEND_OR_CONFIRM");
                if (!why.isEmpty()) out.add(Data.mapOf("kind", kind, "number", d.number(), "customer", d.partnerId(), "missing", String.join("; ", why)));
            }
        }
        return out;
    }

    /** Sales by sales area: order value of confirmed or closed orders per area. */
    public Map<String, Object> bySalesArea(String company) {
        Map<String, long[]> g = new java.util.TreeMap<>();
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).company(company).limit(100_000))) {
            if ("DRAFT".equals(o.status()) || "CANCELLED".equals(o.status())) continue;
            String a = Data.str(o.data(), "salesArea") == null ? "(none)" : Data.str(o.data(), "salesArea");
            long[] x = g.computeIfAbsent(a, k -> new long[2]); x[0]++; x[1] += o.amount();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var e : g.entrySet()) rows.add(Data.mapOf("salesArea", e.getKey(), "orders", e.getValue()[0], "orderValue", e.getValue()[1]));
        return Data.mapOf("rows", rows);
    }

    // ---- scheduled work (SD-082) -----------------------------------------------------------------------------------------------------------------------------

    /** Quotations sent and past their validity (plus grace days) are cancelled with the reason EXPIRED. Returns the numbers. */
    public List<String> expireQuotations(String company, LocalDate today, Principal by) {
        long grace = config.number(SdW1.CFG_EXPIRY_GRACE, company);
        List<String> out = new ArrayList<>();
        for (Doc q : store().list(RecordStore.Query.of(SdDocTypes.QUOTATION).company(company).status("SENT").limit(10_000))) {
            String until = Data.str(q.data(), "validUntil");
            if (until == null || !LocalDate.parse(until).plusDays(grace).isBefore(today)) continue;
            engine.get().transition("sd", SdDocTypes.QUOTATION, q.number(), "cancel", Map.of(), by);
            out.add(q.number());
        }
        return out;
    }

    static List<String> kinds(String... k) { return Arrays.asList(k); }
}
