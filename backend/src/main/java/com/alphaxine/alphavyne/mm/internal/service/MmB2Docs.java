package com.alphaxine.alphavyne.mm.internal.service;

import static com.alphaxine.alphavyne.mm.api.MmB2.*;

import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rules of the wave B2 documents: invoicing plan (MM-081), order confirmation with delivery schedule (MM-036) and service entry sheet (MM-024). */
@Service
public class MmB2Docs {
    private final RecordStores stores;
    private final ConfigApi config;
    private final PurchaseRules purchases;

    public MmB2Docs(RecordStores stores, ConfigApi config, PurchaseRules purchases) { this.stores = stores; this.config = config; this.purchases = purchases; }

    RecordStore store() { return stores.of("mm"); }

    private Doc order(String number) { return store().find(MmDocTypes.PO, number).orElseThrow(() -> new PlatformException.Invalid("Purchase order " + number + " does not exist.")); }

    private static Map<Long, Map<String, Object>> byNo(Doc po) {
        Map<Long, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) m.put(Data.lng(l, "lineNo"), l);
        return m;
    }

    private static boolean openPo(Doc po) { return po.status().equals("RELEASED") || po.status().equals("PARTIALLY_RECEIVED"); }

    // ---- invoicing plan -------------------------------------------------------------------------------------------------------------------

    Doc savePlan(Doc d) {
        if (!config.bool(CFG_INVOICING_PLAN, null)) throw new PlatformException.Invalid("Invoicing plans are switched off (configuration " + CFG_INVOICING_PLAN + ").");
        Doc po = order(Data.str(d.data(), "po"));
        Map<Long, Map<String, Object>> lines = byNo(po);
        List<String> errors = new ArrayList<>();
        Map<Long, Long> total = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "poLine");
            if (!lines.containsKey(no)) { errors.add("Purchase order " + po.number() + " has no line " + no + "."); continue; }
            if (Data.lng(l, "amount") <= 0) errors.add("Plan line " + Data.lng(l, "lineNo") + ": the amount must be above zero.");
            total.merge(no, Data.lng(l, "amount"), Long::sum);
        }
        total.forEach((no, v) -> { if (lines.get(no) != null && v != Data.lng(lines.get(no), "netAmount")) errors.add("PO line " + no + ": the plan releases " + v + " but the line is worth " + Data.lng(lines.get(no), "netAmount") + "; the plan must add up to the line value."); });
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withCurrency(po.currency()).withAmount(total.values().stream().mapToLong(Long::longValue).sum());
    }

    Doc actPlan(Doc d, String action) {
        if ("activate".equals(action)) {
            for (Doc o : store().list(RecordStore.Query.of(MmB2Types.INVPLAN).status("ACTIVE").data("po", Data.str(d.data(), "po")).limit(50)))
                throw new PlatformException.Conflict("Purchase order " + Data.str(d.data(), "po") + " already has the active invoicing plan " + o.number() + "; close it first.");
        }
        return d;
    }

    /** Errors for invoice lines that would invoice more than the active plan has released by the invoice date. Empty when the switch is off or no plan covers the line. */
    List<String> planErrors(Doc iv, Doc po, Map<Long, Long> invoiceValueByPoLine) {
        List<String> e = new ArrayList<>();
        if (!config.bool(CFG_INVOICING_PLAN, iv.companyCode())) return e;
        LocalDate on = LocalDate.parse(Data.str(iv.data(), "docDate"));
        for (Doc plan : store().list(RecordStore.Query.of(MmB2Types.INVPLAN).status("ACTIVE").data("po", po.number()).limit(5))) {
            Map<Long, Long> released = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(plan.data())) if (!LocalDate.parse(Data.str(l, "dueDate")).isAfter(on)) released.merge(Data.lng(l, "poLine"), Data.lng(l, "amount"), Long::sum);
            Map<Long, Boolean> planned = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(plan.data())) planned.put(Data.lng(l, "poLine"), true);
            for (var x : invoiceValueByPoLine.entrySet()) {
                if (!planned.containsKey(x.getKey())) continue;
                Map<String, Object> pl = byNo(po).get(x.getKey());
                long before = Qty.value(Data.lng(pl, "invoicedMilli"), Data.lng(pl, "unitPrice"));
                long limit = released.getOrDefault(x.getKey(), 0L);
                if (before + x.getValue() > limit) e.add("PO line " + x.getKey() + ": invoicing plan " + plan.number() + " has released " + limit + " by " + on + "; this invoice would bring the invoiced value to " + (before + x.getValue()) + ".");
            }
        }
        return e;
    }

    // ---- order confirmation -----------------------------------------------------------------------------------------------------------------

    Doc saveConfirmation(Doc d) {
        Doc po = order(Data.str(d.data(), "po"));
        List<String> errors = new ArrayList<>();
        if (!openPo(po)) errors.add("Purchase order " + po.number() + " is " + po.status() + "; only an open order can be confirmed.");
        Map<Long, Map<String, Object>> lines = byNo(po);
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (!lines.containsKey(Data.lng(l, "poLine"))) errors.add("Purchase order " + po.number() + " has no line " + Data.lng(l, "poLine") + ".");
            if (Qty.milli(l, "qty") <= 0) errors.add("The confirmed quantity must be above zero.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    Doc confirm(Doc d, Principal by) {
        String poNo = Data.str(d.data(), "po");
        Doc po = store().findForUpdate(MmDocTypes.PO, poNo).orElseThrow();
        if (!openPo(po)) throw new PlatformException.Conflict("Purchase order " + poNo + " is " + po.status() + ".");
        purchases.updateOrder(poNo, by.username(), pls -> {
            Map<Long, List<Object>> sched = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(d.data())) sched.computeIfAbsent(Data.lng(l, "poLine"), k -> new ArrayList<>()).add(Data.mapOf("date", Data.str(l, "date"), "qtyMilli", Qty.milli(l, "qty"), "confirmation", d.number()));
            for (Map<String, Object> pl : pls) {
                List<Object> s = sched.get(Data.lng(pl, "lineNo"));
                if (s == null) continue;
                pl.put("schedule", s);
                pl.put("confirmedDate", s.stream().map(x -> (String) ((Map<?, ?>) x).get("date")).max(String::compareTo).orElse(null));
            }
            return pls;
        });
        return d;
    }

    // ---- service entry sheet --------------------------------------------------------------------------------------------------------------------

    Doc saveEntry(Doc d) {
        if (!config.bool(CFG_SES, d.companyCode())) throw new PlatformException.Invalid("Service entry sheets are switched off (configuration " + CFG_SES + ").");
        Doc po = order(Data.str(d.data(), "po"));
        List<String> errors = new ArrayList<>();
        if (!openPo(po)) errors.add("Purchase order " + po.number() + " is " + po.status() + "; services can only be entered against an open order.");
        if (!po.companyCode().equals(d.companyCode())) errors.add("The company code must match the purchase order (" + po.companyCode() + ").");
        if (LocalDate.parse(Data.str(d.data(), "periodTo")).isBefore(LocalDate.parse(Data.str(d.data(), "periodFrom")))) errors.add("The service period ends before it starts.");
        Map<Long, Map<String, Object>> lines = byNo(po);
        Map<Long, Long> sheet = new LinkedHashMap<>();
        long total = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "poLine");
            Map<String, Object> pl = lines.get(no);
            if (pl == null) { errors.add("Purchase order " + po.number() + " has no line " + no + "."); continue; }
            if (!ServiceAccrual.isService(pl)) { errors.add("PO line " + no + " is not a service line."); continue; }
            long q = Qty.milli(l, "qty");
            if (q <= 0) errors.add("PO line " + no + ": the quantity must be above zero.");
            sheet.merge(no, q, Long::sum);
            l.put("value", Qty.value(q, Data.lng(pl, "unitPrice")));
            total += Qty.value(q, Data.lng(pl, "unitPrice"));
            out.add(l);
        }
        for (var x : sheet.entrySet()) {
            Map<String, Object> pl = lines.get(x.getKey());
            if (pl == null) continue;
            long entered = 0;
            for (Doc o : store().list(RecordStore.Query.of(MmB2Types.SES).data("po", po.number()).limit(2000))) {
                if (o.number().equals(d.number()) || o.status().equals("REJECTED")) continue;
                for (Map<String, Object> l : Data.lines(o.data())) if (Data.lng(l, "poLine") == x.getKey()) entered += Qty.milli(l, "qty");
            }
            if (entered + x.getValue() > Data.lng(pl, "qtyMilli")) errors.add("PO line " + x.getKey() + ": " + Qty.text(entered) + " is already entered on other sheets; with this sheet it would exceed the ordered " + Qty.text(Data.lng(pl, "qtyMilli")) + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("vendor", Data.str(po.data(), "vendor"));
        return d.withData(m).withAmount(total).withPartner(Data.str(po.data(), "vendor"));
    }

    Doc actEntry(Doc d, String action, Map<String, Object> params, Principal by) {
        if ("accept".equals(action)) {
            if (by.username().equals(d.createdBy())) throw new PlatformException.Invalid("A service entry sheet is accepted by a second person, not by the person who entered it.");
            return d.put("acceptedBy", by.username());
        }
        if ("reject".equals(action)) return d.put("rejectReason", Data.str(params, "reason"));
        return d;
    }

    /** Quantity of a service PO line accepted on service entry sheets and not yet received. Used by the receipt gate while mm.b2.service_entry is on. */
    long acceptedOpen(String po, long line, long receivedMilli) {
        long accepted = 0;
        for (Doc o : store().list(RecordStore.Query.of(MmB2Types.SES).status("ACCEPTED").data("po", po).limit(2000))) for (Map<String, Object> l : Data.lines(o.data())) if (Data.lng(l, "poLine") == line) accepted += Qty.milli(l, "qty");
        return accepted - receivedMilli;
    }
}
