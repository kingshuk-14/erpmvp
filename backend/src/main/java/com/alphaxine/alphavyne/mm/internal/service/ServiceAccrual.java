package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.mm.api.CostObjectBooking;
import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Service purchase orders booked to cost objects at receipt (WP-05, A-400). A purchase order line of kind SERVICE carries a cost object (cost centre, project, production or maintenance
 * order), validated with the same {@link CostObjectCheck} and {@link CostObjectBooking#precheck} as reservations and issues. Receiving it does not move stock: it posts
 * Dr expense (account by service type) / Cr GR/IR clearing with the business event {@code GR_SERVICE}, and books the same value as an actual on the cost object, in the transaction of the
 * receipt. The vendor invoice is unchanged: the existing three-way match, tolerances and blocked-invoice path debit GR/IR at the order price (INVOICE_RECEIPT). Everything is behind
 * {@code mm.service_accrual_enabled} (default false). A posted service receipt is not reversed here (A-765).
 */
@Service
public class ServiceAccrual {
    public static final String SERVICE = "SERVICE", GOODS = "GOODS", DEFAULT_TYPE = "SERVICE";
    private final ConfigApi config;
    private final OrgDirectory org;
    private final List<CostObjectCheck> checks;
    private final List<CostObjectBooking> bookings;
    private final PostingApi posting;

    public ServiceAccrual(ConfigApi config, OrgDirectory org, List<CostObjectCheck> checks, List<CostObjectBooking> bookings, PostingApi posting) {
        this.config = config; this.org = org; this.checks = checks; this.bookings = bookings; this.posting = posting;
    }

    public boolean enabled(String companyCode) { return config.bool(MmConfigKeys.SERVICE_ACCRUAL, companyCode); }

    public static boolean isService(Map<String, Object> line) { return SERVICE.equals(Data.str(line, "lineKind")); }

    /** Errors of the service-related fields of the lines of a purchase order (empty when fine). Goods lines may not carry cost object data. */
    public List<String> validate(String companyCode, List<Map<String, Object>> lines) {
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo");
            String kind = Data.str(l, "lineKind"), type = Data.str(l, "costObjectType"), obj = Data.str(l, "costObject");
            if (kind != null && !GOODS.equals(kind) && !SERVICE.equals(kind)) { errors.add("Line " + no + ": the line kind is GOODS or SERVICE."); continue; }
            if (Data.str(l, "internalOrder") != null && !lineCostObjects(companyCode)) errors.add("Line " + no + ": an internal order on the line needs " + com.alphaxine.alphavyne.mm.api.MmW1.CFG_LINE_COST_OBJECTS + ".");
            if (!SERVICE.equals(kind) && lineCostObjects(companyCode)) {   // wave W1: a goods line may carry a cost object (a commitment only; nothing is booked at receipt)
                if (Data.str(l, "serviceType") != null) errors.add("Line " + no + ": only a SERVICE line carries a service type.");
                errors.addAll(lineCostObjectErrors(no, type, obj, companyCode, Data.str(l, "wbs")));
                continue;
            }
            if (!SERVICE.equals(kind)) {
                if (type != null || obj != null || Data.str(l, "serviceType") != null || Data.str(l, "wbs") != null) errors.add("Line " + no + ": only a SERVICE line carries a service type and a cost object.");
                continue;
            }
            if (!enabled(companyCode)) { errors.add("Line " + no + ": service lines are switched off (configuration " + MmConfigKeys.SERVICE_ACCRUAL + ")."); continue; }
            if (type == null || obj == null) { errors.add("Line " + no + ": a service line needs the cost object type and the cost object it is charged to."); continue; }
            errors.addAll(costObjectErrors(no, type, obj, companyCode, Data.str(l, "wbs")));
        }
        return errors;
    }

    public boolean lineCostObjects(String companyCode) { return config.bool(com.alphaxine.alphavyne.mm.api.MmW1.CFG_LINE_COST_OBJECTS, companyCode); }

    /** Errors of the optional cost object of a requisition or goods order line (both type and object, or neither); existence only: nothing is booked from such a line. */
    public List<String> lineCostObjectErrors(long no, String type, String obj, String companyCode, String wbs) {
        List<String> errors = new ArrayList<>();
        if (type == null && obj == null) { if (wbs != null) errors.add("Line " + no + ": a WBS element needs the project cost object."); return errors; }
        if (type == null || obj == null) { errors.add("Line " + no + ": give both the cost object type and the cost object."); return errors; }
        if (!java.util.Arrays.asList(com.alphaxine.alphavyne.mm.api.MmDocTypes.COST_OBJECTS).contains(type)) { errors.add("Line " + no + ": unknown cost object type " + type + "."); return errors; }
        try {
            if ("COST_CENTER".equals(type)) { if (!org.costCentreExists(obj)) errors.add("Line " + no + ": cost centre " + obj + " does not exist or is inactive."); }
            else {
                CostObjectCheck c = checks.stream().filter(x -> x.type().equals(type)).findFirst().orElse(null);
                if (c == null) errors.add("Line " + no + ": cost object type " + type + " cannot be validated here: the module that owns it is not available.");
                else c.validate(obj, companyCode);
            }
        } catch (PlatformException.Invalid e) { errors.addAll(e.errors().stream().map(x -> "Line " + no + ": " + x).toList()); }
        if (wbs != null && !"PROJECT".equals(type)) errors.add("Line " + no + ": a WBS element belongs to a project cost object.");
        return errors;
    }

    /** Wave W1: the cost-object fields of a requisition's lines; refused while mm.w1.line_cost_objects is off. */
    public List<String> validateRequisition(String companyCode, List<Map<String, Object>> lines) {
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo");
            String type = Data.str(l, "costObjectType"), obj = Data.str(l, "costObject"), wbs = Data.str(l, "wbs");
            if (type == null && obj == null && wbs == null && Data.str(l, "internalOrder") == null) continue;
            if (!lineCostObjects(companyCode)) { errors.add("Line " + no + ": a cost object on a requisition line needs " + com.alphaxine.alphavyne.mm.api.MmW1.CFG_LINE_COST_OBJECTS + "."); continue; }
            errors.addAll(lineCostObjectErrors(no, type, obj, companyCode, wbs));
        }
        return errors;
    }

    private List<String> costObjectErrors(long no, String type, String obj, String companyCode, String wbs) {
        List<String> errors = new ArrayList<>();
        try {
            if ("COST_CENTER".equals(type)) {
                if (!org.costCentreExists(obj)) errors.add("Line " + no + ": cost centre " + obj + " does not exist or is inactive.");
            } else {
                CostObjectCheck c = checks.stream().filter(x -> x.type().equals(type)).findFirst().orElse(null);
                if (c == null) errors.add("Line " + no + ": cost object type " + type + " cannot be validated here: the module that owns it is not available.");
                else c.validate(obj, companyCode);
            }
            if (errors.isEmpty()) {
                var b = bookings.stream().filter(x -> x.type().equals(type)).findFirst();
                if (b.isEmpty()) errors.add("Line " + no + ": nothing books actual cost to a cost object of type " + type + ".");
                else b.get().precheck(companyCode, obj, wbs);
            }
        } catch (PlatformException.Invalid e) { errors.addAll(e.errors().stream().map(x -> "Line " + no + ": " + x).toList()); }
        return errors;
    }

    /** The ledger dimensions a cost object gives the posting (A-1300): a cost centre, or a project and its WBS element. Other cost object types give none. */
    static LineDimensions costObjectDimensions(String type, String object, String wbs) {
        if ("COST_CENTER".equals(type)) return LineDimensions.of(object, null, null, null, null);
        if ("PROJECT".equals(type)) return LineDimensions.of(null, null, null, object, LineDimensions.qualifiedWbs(object, wbs));
        return null;
    }

    /** The service type of a line: the account determination key (material group dimension of the posting). */
    public static String serviceType(Map<String, Object> poLine) { String t = Data.str(poLine, "serviceType"); return t == null || t.isBlank() ? DEFAULT_TYPE : t.trim().toUpperCase(java.util.Locale.ROOT); }

    /** A-764: true when the line carries no service type. Such a line is NOT defaulted to professional fees: it posts to the SERVICE_SUSPENSE key. */
    public static boolean unclassified(Map<String, Object> poLine) { String t = Data.str(poLine, "serviceType"); return t == null || t.isBlank(); }

    /**
     * Posts the receipt of the service lines of a goods receipt document: one FI document (expense per service type against GR/IR) and one cost object booking per line. Returns the FI document
     * id and number. {@code received} pairs the receipt line with its purchase order line.
     */
    public Map<String, Object> receive(Doc gr, String poNumber, String currency, LocalDate date, List<Map<String, Map<String, Object>>> received, Principal by) {
        if (!enabled(gr.companyCode())) throw new PlatformException.Conflict("Service lines are switched off (configuration " + MmConfigKeys.SERVICE_ACCRUAL + "); the receipt of purchase order " + poNumber + " service lines cannot be posted.");
        Map<String, Long> byType = new LinkedHashMap<>();   // service type, plus the ledger dimensions of the cost object when fi.ledger.dimensions.enabled is on (A-1300)
        Map<String, String> typeOfKey = new LinkedHashMap<>();
        Map<String, LineDimensions> dimsOfKey = new LinkedHashMap<>();
        boolean dimsOn = config.bool(FiLedgerDims.CFG_ENABLED, gr.companyCode());
        long suspense = 0;
        List<String> errors = new ArrayList<>();
        for (Map<String, Map<String, Object>> pair : received) {
            Map<String, Object> l = pair.get("receipt"), pl = pair.get("order");
            long no = Data.lng(pl, "lineNo");
            errors.addAll(costObjectErrors(no, Data.str(pl, "costObjectType"), Data.str(pl, "costObject"), gr.companyCode(), Data.str(pl, "wbs")));
            long v = Qty.value(Qty.milli(l, "qty"), Data.lng(pl, "unitPrice"));
            if (unclassified(pl)) suspense += v;
            else {
                LineDimensions ld = dimsOn ? costObjectDimensions(Data.str(pl, "costObjectType"), Data.str(pl, "costObject"), Data.str(pl, "wbs")) : null;
                String key = ld == null ? serviceType(pl) : serviceType(pl) + "|" + ld;
                typeOfKey.put(key, serviceType(pl)); dimsOfKey.put(key, ld);
                byType.merge(key, v, Long::sum);
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        List<PostingRequest.Item> items = new ArrayList<>();
        byType.forEach((k, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", typeOfKey.get(k)), "Service receipt " + gr.number() + " " + typeOfKey.get(k), dimsOfKey.get(k))); });
        Map<String, Object> out = new LinkedHashMap<>();
        if (!items.isEmpty()) {
            PostingResult r = posting.post(new PostingRequest(BusinessEvents.GR_SERVICE, gr.companyCode(), date, currency, "mm", ReceivingService.SOURCE_GR, gr.number() + "/SVC", null,
                    "Service receipt " + gr.number() + " for " + poNumber, Data.str(gr.data(), "deliveryNote"), Map.of(), items, List.of(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_PO", poNumber)), by.username()));
            out.put("fiDocumentSvc", r.documentId()); out.put("fiNumberSvc", r.documentNumber());
        }
        if (suspense > 0) {
            PostingResult r = posting.post(new PostingRequest(BusinessEvents.GR_SERVICE_SUSPENSE, gr.companyCode(), date, currency, "mm", ReceivingService.SOURCE_GR, gr.number() + "/SVCS", null,
                    "Service receipt " + gr.number() + " for " + poNumber + " without a service type (suspense)", Data.str(gr.data(), "deliveryNote"), Map.of(), List.of(new PostingRequest.Item("VALUE", suspense, Map.of(), "Service receipt " + gr.number() + " unclassified")),
                    List.of(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_PO", poNumber)), by.username()));
            out.put("fiDocumentSuspense", r.documentId()); out.put("fiNumberSuspense", r.documentNumber()); out.put("suspenseValue", suspense);
        }
        long booked = 0;
        for (Map<String, Map<String, Object>> pair : received) {
            Map<String, Object> l = pair.get("receipt"), pl = pair.get("order");
            long value = Qty.value(Qty.milli(l, "qty"), Data.lng(pl, "unitPrice"));
            if (value <= 0) continue;
            String type = Data.str(pl, "costObjectType");
            CostObjectBooking b = bookings.stream().filter(x -> x.type().equals(type)).findFirst().orElseThrow(() -> new PlatformException.Invalid("Nothing books actual cost to a cost object of type " + type + "."));
            b.book(new CostObjectBooking.Booking(gr.companyCode(), date, currency, Data.str(pl, "costObject"), Data.str(pl, "wbs"), value, gr.number(), "Service receipt " + gr.number() + " " + Data.str(pl, "material")), by);
            booked += value;
        }
        out.put("costBooked", booked);
        return out;
    }
}
