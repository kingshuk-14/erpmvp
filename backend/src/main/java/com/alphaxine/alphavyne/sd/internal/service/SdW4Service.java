package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.api.SdW2;
import com.alphaxine.alphavyne.sd.api.SdW4;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave W4 Sales rules. Each part runs only while its switch is on and none of them names an account: SD-002 customer defaults, SD-018 item categories, SD-048 delivery rules per customer and material and the delivery
 * proposal, SD-060 and SD-031 revenue dimensions of the billing posting, SD-079 profitability by characteristics.
 */
@Service
public class SdW4Service {
    private final RecordStores stores;
    private final ConfigApi config;

    public SdW4Service(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore sd() { return stores.of("sd"); }

    private Doc ref(String kind, String code) { return code == null ? null : sd().find("ref." + kind, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    private static boolean blank(Object v) { return v == null || (v instanceof String s && s.isBlank()); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    // ---- SD-002 customer defaults ------------------------------------------------------------------------------------------------------------------

    /** Shipping condition and delivery priority of the customer's sales data go to a blank field of a new order (payment terms and incoterm are W1's). Only while sd.w4.customer_defaults is on. */
    public Map<String, Object> customerDefaults(String company, Map<String, Object> m) {
        if (!config.bool(SdW4.CFG_CUSTOMER_DEFAULTS, company)) return m;
        Doc cs = ref(SdW1.CUSTOMER_SALES, Data.str(m, "customer"));
        if (cs == null) return m;
        Map<String, Object> out = new LinkedHashMap<>(m);
        if (blank(out.get("shippingCondition")) && Data.str(cs.data(), "shippingCondition") != null) out.put("shippingCondition", Data.str(cs.data(), "shippingCondition"));
        if (blank(out.get("deliveryPriority")) && cs.data().get("deliveryPriority") != null) out.put("deliveryPriority", Data.lng(cs.data(), "deliveryPriority"));
        return out;
    }

    // ---- SD-018 item categories ---------------------------------------------------------------------------------------------------------------------

    /** The behaviour of a line (STANDARD, FREE_OF_CHARGE, NON_STOCK): the category named on the line, else the item category group of the material's sales data. Null when item categories are off or none applies. */
    public String behaviour(String company, Map<String, Object> line) {
        if (!config.bool(SdW4.CFG_ITEM_CATEGORIES, company)) return null;
        String code = Data.str(line, "itemCategory");
        if (code == null) { Doc ms = ref(SdW1.MATSALES, Data.str(line, "material")); code = ms == null ? null : Data.str(ms.data(), "itemCategoryGroup"); }
        if (code == null) return null;
        Doc c = ref(SdW4.ITEM_CATEGORY, code.trim().toUpperCase(Locale.ROOT));
        return c == null ? null : Data.str(c.data(), "behaviour");
    }

    /** Checks the named categories before pricing: a category named on a line must exist (while the switch is on). */
    public void checkCategories(String company, List<Map<String, Object>> lines, List<String> errors) {
        if (!config.bool(SdW4.CFG_ITEM_CATEGORIES, company)) return;
        for (Map<String, Object> l : lines) {
            String code = Data.str(l, "itemCategory");
            if (code != null && ref(SdW4.ITEM_CATEGORY, code.trim().toUpperCase(Locale.ROOT)) == null) errors.add("Line " + Data.lng(l, "lineNo") + ": item category " + code + " does not exist or is not active.");
        }
    }

    /** After pricing: a free-of-charge line is worth nothing (the list price stays on the line for information), a non-stock line is marked so that availability and delivery skip stock. Returns the corrected total. */
    public long applyCategories(String company, List<Map<String, Object>> lines, long total) {
        if (!config.bool(SdW4.CFG_ITEM_CATEGORIES, company)) { for (Map<String, Object> l : lines) { l.remove("categoryBehaviour"); } return total; }
        for (Map<String, Object> l : lines) {
            String b = behaviour(company, l);
            l.remove("categoryBehaviour"); l.remove("freeOfCharge");
            if (b == null || "STANDARD".equals(b)) continue;
            l.put("categoryBehaviour", b);
            if (SdW4.BEHAVIOUR_FREE.equals(b)) {
                long v = l.get("netAmount") == null ? 0 : Data.lng(l, "netAmount");
                total -= v;
                l.put("freeValue", v); l.put("freeOfCharge", true); l.put("unitPrice", 0L); l.put("netAmount", 0L); l.remove("lineValueExact"); l.remove("exactBasisMilli");
            }
        }
        return total;
    }

    /** True for an order line that is a service or licence line (no stock, no availability check). */
    public static boolean nonStock(Map<String, Object> orderLine) { return SdW4.BEHAVIOUR_NON_STOCK.equals(Data.str(orderLine, "categoryBehaviour")); }

    // ---- SD-048 delivery rules ----------------------------------------------------------------------------------------------------------------------

    public boolean rulesOn(String company) { return config.bool(SdW4.CFG_DELIVERY_RULES, company); }

    private Long tol(Doc d, String key) { return d == null || d.data().get(key) == null || Data.str(d.data(), key) == null ? null : Math.max(0, Data.lng(d.data(), key)); }

    private long companyTol(String company, String key) { return config.bool(SdW2.CFG_DELIVERY_RULES, company) ? Math.max(0, config.number(key, company)) : 0; }

    /** Over-delivery tolerance in basis points: the material's, else the customer's, else the company setting (while sd.delivery.rules_enabled is on). */
    public long overBp(String company, String customer, String material) {
        Long m = tol(ref(SdW1.MATSALES, material), "overToleranceBp"), c = tol(ref(SdW1.CUSTOMER_SALES, customer), "overToleranceBp");
        return m != null ? m : c != null ? c : companyTol(company, SdW2.CFG_OVER_TOLERANCE_BP);
    }

    public long underBp(String company, String customer, String material) {
        Long m = tol(ref(SdW1.MATSALES, material), "underToleranceBp"), c = tol(ref(SdW1.CUSTOMER_SALES, customer), "underToleranceBp");
        return m != null ? m : c != null ? c : companyTol(company, SdW2.CFG_UNDER_TOLERANCE_BP);
    }

    /** Whether the customer takes complete deliveries only: the customer's partial-delivery rule, else the company setting. */
    public boolean completeOnly(String company, String customer) {
        Doc cs = ref(SdW1.CUSTOMER_SALES, customer);
        String rule = cs == null ? null : Data.str(cs.data(), "partialDelivery");
        if (rule != null) return "COMPLETE".equals(rule);
        return config.bool(SdW2.CFG_DELIVERY_RULES, company) && config.bool(SdW2.CFG_COMPLETE_ONLY, company);
    }

    // ---- SD-048 delivery proposal --------------------------------------------------------------------------------------------------------------------

    /**
     * The proposal of deliveries (SD-048 delivery groups and combined deliveries): open lines of confirmed orders due on or before {@code asOf}, grouped by sold-to party, plant, storage location, shipping condition,
     * incoterm and priority; orders of a customer whose sales data allows combination share a group, others stay one group per order. Nothing is created.
     */
    public Map<String, Object> deliveryProposal(String company, String plant, LocalDate asOf) {
        requireOn(SdW4.CFG_DELIVERY_PROPOSAL, "The delivery proposal");
        Map<String, Map<String, Object>> groups = new TreeMap<>();
        List<Doc> orders = new ArrayList<>();
        for (String st : new String[] {"OPEN", "PARTIALLY_DELIVERED"}) orders.addAll(sd().list(RecordStore.Query.of(SdDocTypes.ORDER).company(company).status(st).limit(100_000)));
        long lines = 0;
        for (Doc o : orders) {
            if (plant != null && !plant.equals(Data.str(o.data(), "plant"))) continue;
            if (Data.bool(o.data(), "creditBlocked") || Data.bool(o.data(), "exportHold")) continue;
            String req = Data.str(o.data(), "requestedDate");
            if (asOf != null && req != null && LocalDate.parse(req).isAfter(asOf)) continue;
            String customer = Data.str(o.data(), "customer");
            Doc cs = ref(SdW1.CUSTOMER_SALES, customer);
            boolean combine = cs != null && Data.bool(cs.data(), "orderCombination");
            long prio = o.data().get("deliveryPriority") == null ? 9 : Data.lng(o.data(), "deliveryPriority");
            String key = String.format("%02d|%s|%s|%s|%s|%s|%s", prio, customer, Data.str(o.data(), "plant"), Data.str(o.data(), "storageLocation"), Data.str(o.data(), "shippingCondition"), Data.str(o.data(), "incoterm"), combine ? "*" : o.number());
            List<Object> out = new ArrayList<>();
            boolean allOpen = true;
            for (Map<String, Object> l : Data.lines(o.data())) {
                if (Data.str(l, "rejectionReason") != null || Data.str(l, "lineDeliveryBlock") != null) { allOpen = false; continue; }
                long open = Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli");
                if (open <= 0) continue;
                out.add(Data.mapOf("order", o.number(), "line", Data.lng(l, "lineNo"), "material", Data.str(l, "material"), "openMilli", open, "uom", Data.str(l, "uom"), "nonStock", nonStock(l)));
            }
            if (out.isEmpty()) continue;
            @SuppressWarnings("unchecked") Map<String, Object> g = groups.computeIfAbsent(key, k -> Data.mapOf("customer", customer, "plant", Data.str(o.data(), "plant"), "storageLocation", Data.str(o.data(), "storageLocation"), "shippingCondition", Data.str(o.data(), "shippingCondition"),
                    "incoterm", Data.str(o.data(), "incoterm"), "priority", prio == 9 && o.data().get("deliveryPriority") == null ? null : (Object) prio, "completeOnly", completeOnly(company, customer), "combined", combine, "orders", new ArrayList<String>(), "lines", new ArrayList<Object>()));
            ((List<String>) g.get("orders")).add(o.number());
            ((List<Object>) g.get("lines")).addAll(out);
            lines += out.size();
            if (!allOpen && Data.bool(g, "completeOnly")) g.put("incompleteNote", "Order " + o.number() + " has a rejected or blocked line; a complete delivery is not possible until it is released.");
        }
        return Data.mapOf("company", company, "asOf", asOf == null ? null : asOf.toString(), "groups", new ArrayList<>(groups.values()), "lines", lines);
    }

    // ---- SD-060, SD-031 revenue dimensions of the billing posting ---------------------------------------------------------------------------------

    /**
     * The posting request of an invoice or credit memo with the revenue split by revenue group (the material group of the NET item, so that Finance's own determination rules choose the account) and the order's profit
     * centre, segment, project and WBS as ledger dimensions. No account is named here. Returns the request unchanged while sd.w4.billing_dimensions is off, when nothing is set, or when the lines do not add up to the NET item.
     */
    public PostingRequest billingDimensions(PostingRequest req, Doc billingOrCredit, Doc order) {
        if (!config.bool(SdW4.CFG_BILLING_DIMENSIONS, req.companyCode())) return req;
        PostingRequest out = req;
        List<PostingRequest.Item> items = new ArrayList<>(req.items());
        long netItem = items.stream().filter(i -> "NET".equals(i.component())).mapToLong(PostingRequest.Item::amount).sum();
        Map<String, Long> byGroup = new LinkedHashMap<>();
        long sum = 0;
        boolean anyGroup = false;
        for (Map<String, Object> l : Data.lines(billingOrCredit.data())) {
            long v = l.get("netAmount") == null ? 0 : Data.lng(l, "netAmount");
            Doc ms = ref(SdW1.MATSALES, Data.str(l, "material"));
            String g = ms == null ? null : Data.str(ms.data(), "revenueGroup");
            if (g != null) anyGroup = true;
            byGroup.merge(g == null ? "" : g, v, Long::sum);
            sum += v;
        }
        if (anyGroup && sum == netItem && byGroup.values().stream().allMatch(v -> v >= 0)) {
            List<PostingRequest.Item> split = new ArrayList<>();
            for (PostingRequest.Item i : items) {
                if (!"NET".equals(i.component())) { split.add(i); continue; }
                for (var e : byGroup.entrySet()) if (e.getValue() > 0) split.add(new PostingRequest.Item("NET", e.getValue(), e.getKey().isEmpty() ? Map.of() : Map.of("materialGroup", e.getKey()), i.memo() == null ? null : i.memo(), i.ledger()));
            }
            out = new PostingRequest(req.businessEvent(), req.companyCode(), req.postingDate(), req.currency(), req.sourceModule(), req.sourceType(), req.sourceId(), req.partnerId(), req.narration(), req.reference(), req.dimensions(), split, req.follows(), req.postedBy(), req.exchangeRate(), req.ledgerDimensions());
        }
        if (order != null) {
            String project = Data.str(order.data(), "project"), wbs = Data.str(order.data(), "wbs");
            LineDimensions ld = LineDimensions.of(null, Data.str(order.data(), "profitCentre"), Data.str(order.data(), "segment"), project, LineDimensions.qualifiedWbs(project, wbs));
            if (ld != null) out = out.withLedgerDimensions(ld);
        }
        return out;
    }

    /** Refuses a WBS element without a project (a WBS code is unique only inside its project). */
    public void checkDimensions(String company, Map<String, Object> m, List<String> errors) {
        if (!config.bool(SdW4.CFG_BILLING_DIMENSIONS, company)) return;
        if (Data.str(m, "wbs") != null && Data.str(m, "project") == null) errors.add("A WBS element needs its project.");
    }

    // ---- SD-079 profitability ---------------------------------------------------------------------------------------------------------------------

    public static final List<String> CHARACTERISTICS = List.of("CUSTOMER", "MATERIAL", "SALES_AREA", "CHANNEL", "DIVISION", "SALES_ORG", "MONTH", "CURRENCY");

    /**
     * Profitability of posted billing and credit memos by one to three characteristics (SD-079): value fields revenue, discount (list value less net), credits, net revenue, cost of sales (stamped at goods issue, pro rata),
     * margin and margin in basis points. Reading only; nothing is posted. Documents in another currency than {@code localCurrency} are counted, not mixed in.
     */
    public Map<String, Object> profitability(String company, List<String> by, LocalDate from, LocalDate to, String localCurrency) {
        requireOn(SdW4.CFG_PROFITABILITY, "The profitability analysis");
        if (by == null || by.isEmpty() || by.size() > 3) throw new PlatformException.Invalid("Name one to three characteristics: " + CHARACTERISTICS + ".");
        for (String c : by) if (!CHARACTERISTICS.contains(c)) throw new PlatformException.Invalid("Unknown characteristic " + c + "; use " + CHARACTERISTICS + ".");
        Map<String, long[]> groups = new TreeMap<>();   // revenue, discount, credits, cost, qty
        Map<String, Doc> dlCache = new LinkedHashMap<>(), soCache = new LinkedHashMap<>(), blCache = new LinkedHashMap<>(), areaCache = new LinkedHashMap<>();
        long skipped = 0;
        for (Doc b : sd().list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).status("POSTED").limit(100_000))) {
            if (!inRange(b, from, to)) continue;
            if (localCurrency != null && !localCurrency.equals(b.currency())) { skipped++; continue; }
            Doc dl = dlCache.computeIfAbsent(String.valueOf(Data.str(b.data(), "delivery")), k -> sd().find(SdDocTypes.DELIVERY, k).orElse(null));
            Doc so = dl == null ? null : soCache.computeIfAbsent(String.valueOf(Data.str(dl.data(), "salesOrder")), k -> sd().find(SdDocTypes.ORDER, k).orElse(null));
            Map<Long, Map<String, Object>> dll = new LinkedHashMap<>();
            if (dl != null) for (Map<String, Object> l : Data.lines(dl.data())) dll.put(Data.lng(l, "lineNo"), l);
            for (Map<String, Object> l : Data.lines(b.data())) {
                Map<String, Object> dlLine = dll.get(Data.lng(l, "dlLine"));
                long q = Data.lng(l, "qtyMilli"), net = Data.lng(l, "netAmount"), cost = 0, discount = 0;
                if (dlLine != null && Data.lng(dlLine, "qtyMilli") > 0) cost = Math.round(Data.lng(dlLine, "costValue") * (double) q / Data.lng(dlLine, "qtyMilli"));
                if (dlLine != null && Data.lng(dlLine, "qtyMilli") > 0 && so != null) {
                    for (Map<String, Object> ol : Data.lines(so.data())) if (dlLine.get("soLine") != null && Data.lng(ol, "lineNo") == Data.lng(dlLine, "soLine") && ol.get("listUnitPrice") != null) discount = Math.max(0, Qty.value(q, Data.lng(ol, "listUnitPrice")) - net);
                }
                long[] g = groups.computeIfAbsent(key(by, b, l, so, areaCache), k -> new long[5]);
                g[0] += net; g[1] += discount; g[3] += cost; g[4] += q;
            }
        }
        for (Doc c : sd().list(RecordStore.Query.of(SdDocTypes.CREDIT_MEMO).company(company).status("POSTED").limit(100_000))) {
            if (!inRange(c, from, to)) continue;
            if (localCurrency != null && !localCurrency.equals(c.currency())) { skipped++; continue; }
            Doc bl = blCache.computeIfAbsent(String.valueOf(Data.str(c.data(), "billing")), k -> sd().find(SdDocTypes.BILLING, k).orElse(null));
            Doc dl = bl == null ? null : dlCache.computeIfAbsent(String.valueOf(Data.str(bl.data(), "delivery")), k -> sd().find(SdDocTypes.DELIVERY, k).orElse(null));
            Doc so = dl == null ? null : soCache.computeIfAbsent(String.valueOf(Data.str(dl.data(), "salesOrder")), k -> sd().find(SdDocTypes.ORDER, k).orElse(null));
            for (Map<String, Object> l : Data.lines(c.data())) {
                long[] g = groups.computeIfAbsent(key(by, c, l, so, areaCache), k -> new long[5]);
                g[2] += Data.lng(l, "netAmount");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long[] tot = new long[5];
        for (var en : groups.entrySet()) {
            long[] g = en.getValue();
            long netRev = g[0] - g[2], margin = netRev - g[3];
            rows.add(Data.mapOf("key", en.getKey(), "revenue", g[0], "discount", g[1], "credits", g[2], "netRevenue", netRev, "cost", g[3], "margin", margin, "marginBp", netRev == 0 ? 0L : Math.round(margin * 10_000.0 / netRev), "qtyMilli", g[4]));
            for (int i = 0; i < 5; i++) tot[i] += g[i];
        }
        rows.sort(java.util.Comparator.<Map<String, Object>, Long>comparing(r -> (Long) r.get("margin")).reversed());
        return Data.mapOf("by", by, "rows", rows, "revenue", tot[0], "discount", tot[1], "credits", tot[2], "netRevenue", tot[0] - tot[2], "cost", tot[3], "margin", tot[0] - tot[2] - tot[3], "otherCurrencyDocuments", skipped);
    }

    private static boolean inRange(Doc d, LocalDate from, LocalDate to) { return d.docDate() != null && (from == null || !d.docDate().isBefore(from)) && (to == null || !d.docDate().isAfter(to)); }

    private String key(List<String> by, Doc doc, Map<String, Object> line, Doc so, Map<String, Doc> areaCache) {
        List<String> parts = new ArrayList<>();
        for (String c : by) {
            String area = so == null ? null : Data.str(so.data(), "salesArea");
            Doc a = area == null ? null : areaCache.computeIfAbsent(area, k -> ref(SdW1.SALES_AREA, k));
            parts.add(switch (c) {
                case "CUSTOMER" -> String.valueOf(doc.partnerId());
                case "MATERIAL" -> String.valueOf(Data.str(line, "material"));
                case "SALES_AREA" -> area == null ? "(none)" : area;
                case "CHANNEL" -> a == null || Data.str(a.data(), "channel") == null ? "(none)" : Data.str(a.data(), "channel");
                case "DIVISION" -> a == null || Data.str(a.data(), "division") == null ? "(none)" : Data.str(a.data(), "division");
                case "SALES_ORG" -> a == null || Data.str(a.data(), "salesOrg") == null ? "(none)" : Data.str(a.data(), "salesOrg");
                case "CURRENCY" -> String.valueOf(doc.currency());
                default -> doc.docDate().toString().substring(0, 7);
            });
        }
        return String.join(" / ", parts);
    }
}
