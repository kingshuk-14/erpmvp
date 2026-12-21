package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.api.PmW4;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Wave W4 read-only reports and printouts of Plant Maintenance (PM-R13, R38, R39, R46, R47, R22, R27). They read; nothing is written or posted. */
@Service
public class PmW4Reports {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MaintenanceService maintenance;
    private final Clock clock;

    public PmW4Reports(RecordStores stores, ConfigApi config, MaintenanceService maintenance, Clock clock) { this.stores = stores; this.config = config; this.maintenance = maintenance; this.clock = clock; }

    private RecordStore store() { return stores.of("pm"); }

    private static LocalDate date(String s) { return s == null || s.isBlank() ? null : LocalDate.parse(s); }

    private static boolean in(LocalDate d, LocalDate from, LocalDate to) { return d != null && (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)); }

    private static String pct(long a, long b) { return b == 0 ? null : BigDecimal.valueOf(a * 10000).divide(BigDecimal.valueOf(b), 0, RoundingMode.HALF_UP).toPlainString(); }

    private List<Doc> orders() { return store().list(RecordStore.Query.of(PmDocTypes.ORDER).limit(50000)); }

    /** Schedule compliance, planned versus unplanned, backlog and labour confirmed against planned (basis points). */
    public Map<String, Object> kpis(LocalDate from, LocalDate to, LocalDate asOf) {
        LocalDate today = asOf == null ? LocalDate.now(clock) : asOf;
        long prevDue = 0, prevOnTime = 0, planned = 0, unplanned = 0, backlog = 0, plannedMin = 0, actualMin = 0;
        for (Doc o : orders()) {
            if ("CANCELLED".equals(o.status())) continue;
            LocalDate pd = date(Data.str(o.data(), "plannedDate"));
            String type = Data.str(o.data(), "type");
            boolean prev = "PREVENTIVE".equals(type) || "CALIBRATION".equals(type);
            if (in(pd, from, to)) {
                if (prev) { planned++; prevDue++; LocalDate done = date(Data.str(o.data(), "completedOn")); if (done != null && !done.isAfter(pd)) prevOnTime++; } else unplanned++;
            }
            if (("CREATED".equals(o.status()) || "RELEASED".equals(o.status())) && pd != null && pd.isBefore(today)) backlog++;
            for (Map<String, Object> op : Data.lines(Data.mapOf("lines", o.data().get("operations")))) { plannedMin += Data.lng(op, "plannedMinutesMilli"); actualMin += Data.lng(op, "actualMinutesMilli"); }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("from", from == null ? null : from.toString()); r.put("to", to == null ? null : to.toString()); r.put("asOf", today.toString());
        r.put("preventiveDue", prevDue); r.put("preventiveOnTime", prevOnTime); r.put("scheduleComplianceBp", pct(prevOnTime, prevDue));
        r.put("plannedOrders", planned); r.put("unplannedOrders", unplanned); r.put("plannedSharePercentBp", pct(planned, planned + unplanned));
        r.put("backlogOrders", backlog); r.put("operationMinutesPlannedMilli", plannedMin); r.put("operationMinutesConfirmedMilli", actualMin); r.put("confirmedVersusPlannedBp", pct(actualMin, plannedMin));
        return r;
    }

    /** Failures by damage, cause and object-part code and by equipment category: closed or open notifications in the period. */
    public Map<String, Object> failureAnalysis(LocalDate from, LocalDate to) {
        Map<String, Long> damage = new TreeMap<>(), cause = new TreeMap<>(), part = new TreeMap<>(), category = new TreeMap<>();
        long coded = 0, total = 0;
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000))) {
            if ("CANCELLED".equals(n.status()) || "ACTIVITY".equals(Data.str(n.data(), "type"))) continue;
            LocalDate d = n.createdAt() == null ? null : LocalDate.ofInstant(n.createdAt(), java.time.ZoneOffset.UTC);
            if ((from != null || to != null) && !in(d, from, to)) continue;
            total++;
            if (Data.str(n.data(), "damageCode") != null) { coded++; damage.merge(Data.str(n.data(), "damageCode"), 1L, Long::sum); }
            if (Data.str(n.data(), "causeCode") != null) cause.merge(Data.str(n.data(), "causeCode"), 1L, Long::sum);
            if (Data.str(n.data(), "objectPartCode") != null) part.merge(Data.str(n.data(), "objectPartCode"), 1L, Long::sum);
            Doc eq = store().find(PmDocTypes.EQUIPMENT, Data.str(n.data(), "equipment")).orElse(null);
            String cat = eq == null ? null : Data.str(eq.data(), "categoryCode") != null ? Data.str(eq.data(), "categoryCode") : Data.str(eq.data(), "category");
            category.merge(cat == null ? "(none)" : cat, 1L, Long::sum);
        }
        return Data.mapOf("notifications", total, "coded", coded, "byDamage", new LinkedHashMap<>(damage), "byCause", new LinkedHashMap<>(cause), "byObjectPart", new LinkedHashMap<>(part), "byCategory", new LinkedHashMap<>(category));
    }

    /** Notifications past their required end, and those not started after the escalation time of their priority rule. */
    public Map<String, Object> overdueNotifications(LocalDate asOf) {
        LocalDate today = asOf == null ? LocalDate.now(clock) : asOf;
        List<Object> overdue = new ArrayList<>(), escalate = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000))) {
            if ("CLOSED".equals(n.status()) || "CANCELLED".equals(n.status())) continue;
            LocalDate end = date(Data.str(n.data(), "requiredEnd"));
            if (end != null && end.isBefore(today)) overdue.add(Data.mapOf("notification", n.number(), "equipment", Data.str(n.data(), "equipment"), "priority", Data.str(n.data(), "priority"), "requiredEnd", end.toString(), "daysLate", ChronoUnit.DAYS.between(end, today), "status", n.status()));
            Doc rule = store().find("ref." + PmW4.PRIORITY_RULE, String.valueOf(Data.str(n.data(), "priority"))).orElse(null);
            LocalDate start = date(Data.str(n.data(), "requiredStart"));
            if ("OPEN".equals(n.status()) && rule != null && Data.lng(rule.data(), "escalateAfterHours") > 0 && start != null && start.isBefore(today)) escalate.add(Data.mapOf("notification", n.number(), "equipment", Data.str(n.data(), "equipment"), "priority", Data.str(n.data(), "priority"), "requiredStart", start.toString()));
        }
        return Data.mapOf("asOf", today.toString(), "overdue", overdue, "escalate", escalate);
    }

    /** Planned cost (operations at the cost centre's activity rate, parts at the current price) against the actual cost booked on the order. No budget, estimate or posting. */
    public Map<String, Object> costCompare(String number) {
        Doc o = store().find(PmDocTypes.ORDER, number).orElseThrow(() -> new PlatformException.NotFound("Maintenance order " + number + " not found."));
        long rate = maintenance.costingApi().activityRatePerHour(Data.str(o.data(), "costCentre"));
        long labour = 0, parts = 0, minutes = 0;
        for (Map<String, Object> op : Data.lines(Data.mapOf("lines", o.data().get("operations")))) {
            long persons = Math.max(1, Data.lng(op, "persons")), m = Data.lng(op, "plannedMinutesMilli") * persons;
            minutes += m;
            labour += BigDecimal.valueOf(rate).multiply(BigDecimal.valueOf(m)).divide(BigDecimal.valueOf(60_000), 0, RoundingMode.HALF_UP).longValue();
        }
        for (Map<String, Object> l : Data.lines(o.data())) parts += Qty.value(Data.lng(l, "qtyMilli"), maintenance.stockApi().unitPrice(Data.str(l, "material"), Data.str(o.data(), "plant")));
        long actual = Data.lng(o.data(), "partsValue") + Data.lng(o.data(), "labourValue");
        return Data.mapOf("order", number, "plannedLabour", labour, "plannedParts", parts, "plannedTotal", labour + parts, "actualParts", Data.lng(o.data(), "partsValue"), "actualLabour", Data.lng(o.data(), "labourValue"), "actualTotal", actual, "variance", actual - labour - parts, "plannedMinutesMilli", minutes);
    }

    /** Where a spare part is used in the equipment bills of material (active and draft), with the critical flag. */
    public List<Map<String, Object>> whereUsed(String material) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(PmW4.EQUIPBOM).limit(20000)))
            for (Map<String, Object> l : Data.lines(b.data())) if (material.equals(Data.str(l, "material")) && !"RETIRED".equals(b.status()))
                out.add(Data.mapOf("bom", b.number(), "equipment", Data.str(b.data(), "equipment"), "status", b.status(), "qty", Qty.text(Qty.milli(l.get("qty"))), "critical", Data.bool(l, "critical")));
        return out;
    }

    /** Equipment of a class whose characteristic equals the value (or any value). */
    public List<Map<String, Object>> search(String classCode, String characteristic, String value) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(50000))) {
            if (classCode != null && !classCode.equals(Data.str(e.data(), "classCode"))) continue;
            Map<String, String> ch = new LinkedHashMap<>();
            String t = Data.str(e.data(), "characteristics");
            if (t != null) for (String l : t.split("\\R")) { int i = l.indexOf('='); if (i > 0) ch.put(l.substring(0, i).trim().toUpperCase(java.util.Locale.ROOT), l.substring(i + 1).trim()); }
            if (characteristic != null && (!ch.containsKey(characteristic.toUpperCase(java.util.Locale.ROOT)) || (value != null && !value.equalsIgnoreCase(ch.get(characteristic.toUpperCase(java.util.Locale.ROOT)))))) continue;
            out.add(Data.mapOf("equipment", e.number(), "name", Data.str(e.data(), "name"), "classCode", Data.str(e.data(), "classCode") == null ? "" : Data.str(e.data(), "classCode"), "characteristics", new LinkedHashMap<>(ch)));
        }
        return out;
    }

    /** Notifications, orders, installation steps and measurement documents of one piece of equipment, newest first. */
    public Map<String, Object> history(String equipment) {
        Doc eq = store().find(PmDocTypes.EQUIPMENT, equipment).orElseThrow(() -> new PlatformException.NotFound("Equipment " + equipment + " not found."));
        List<Object> notes = new ArrayList<>(), ords = new ArrayList<>(), docs = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).data("equipment", equipment).limit(5000))) notes.add(Data.mapOf("notification", n.number(), "type", Data.str(n.data(), "type"), "status", n.status(), "description", Data.str(n.data(), "description")));
        for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.ORDER).data("equipment", equipment).limit(5000))) ords.add(Data.mapOf("order", o.number(), "type", Data.str(o.data(), "type"), "status", o.status(), "plannedDate", Data.str(o.data(), "plannedDate"), "cost", Data.lng(o.data(), "partsValue") + Data.lng(o.data(), "labourValue")));
        for (Doc pt : store().list(RecordStore.Query.of(PmW4.MEASPOINT).data("equipment", equipment).limit(500)))
            for (Doc m : store().list(RecordStore.Query.of(PmW4.MEASDOC).data("point", pt.number()).limit(2000))) docs.add(Data.mapOf("document", m.number(), "point", pt.number(), "reading", Qty.text(Qty.milli(m.data().get("reading"))), "readAt", Data.str(m.data(), "readAt")));
        return Data.mapOf("equipment", equipment, "name", Data.str(eq.data(), "name"), "installHistory", eq.data().get("installHistory") == null ? List.of() : eq.data().get("installHistory"), "notifications", notes, "orders", ords, "measurements", docs);
    }

    /** Planned operation minutes of open orders per work centre against the capacity of the days in the window (working days = Monday to Friday). */
    public List<Map<String, Object>> capacity(LocalDate from, LocalDate to) {
        long days = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (d.getDayOfWeek().getValue() <= 5) days++;
        Map<String, Long> load = new TreeMap<>();
        for (Doc o : orders()) {
            if (!"CREATED".equals(o.status()) && !"RELEASED".equals(o.status())) continue;
            if (!in(date(Data.str(o.data(), "plannedDate")), from, to)) continue;
            for (Map<String, Object> op : Data.lines(Data.mapOf("lines", o.data().get("operations")))) {
                if ("CONFIRMED".equals(Data.str(op, "status")) || Data.str(op, "workCentre") == null) continue;
                load.merge(Data.str(op, "workCentre"), Math.max(0, Data.lng(op, "plannedMinutesMilli") - Data.lng(op, "actualMinutesMilli")) * Math.max(1, Data.lng(op, "persons")), Long::sum);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc w : store().list(RecordStore.Query.of("ref." + PmW4.WORKCENTRE).status("ACTIVE").limit(2000))) {
            long cap = Data.lng(w.data(), "capacityHoursPerDay") * 60_000L * days, l = load.getOrDefault(w.number(), 0L);
            out.add(Data.mapOf("workCentre", w.number(), "name", Data.str(w.data(), "name"), "capacityMinutesMilli", cap, "loadMinutesMilli", l, "loadBp", pct(l, cap) == null ? "" : pct(l, cap)));
        }
        return out;
    }

    // ---- printouts ---------------------------------------------------------------------------------------------------------------------------

    /** Work order, job ticket (operations and checklist) or pick list (parts) of an order as PDF. */
    public byte[] print(String number, String what) {
        Doc o = store().find(PmDocTypes.ORDER, number).orElseThrow(() -> new PlatformException.NotFound("Maintenance order " + number + " not found."));
        Doc eq = store().find(PmDocTypes.EQUIPMENT, Data.str(o.data(), "equipment")).orElse(null);
        String kind = what == null ? "WORKORDER" : what.toUpperCase(java.util.Locale.ROOT);
        if (!List.of("WORKORDER", "JOBTICKET", "PICKLIST").contains(kind)) throw new PlatformException.Invalid("Print WORKORDER, JOBTICKET or PICKLIST.");
        TablePdf pdf = new TablePdf(null, ("PICKLIST".equals(kind) ? "Pick list " : "JOBTICKET".equals(kind) ? "Job ticket " : "Work order ") + number, Data.str(o.data(), "description") + "  |  equipment " + Data.str(o.data(), "equipment") + (eq == null ? "" : " " + Data.str(eq.data(), "name"))
                + "  |  planned " + Data.str(o.data(), "plannedDate") + "  |  type " + Data.str(o.data(), "type") + "  |  status " + o.status(), "Maintenance order " + number);
        if (!"PICKLIST".equals(kind)) {
            List<List<String>> ops = new ArrayList<>();
            for (Map<String, Object> op : Data.lines(Data.mapOf("lines", o.data().get("operations")))) ops.add(List.of(String.valueOf(Data.lng(op, "opNo")), String.valueOf(Data.str(op, "text")), String.valueOf(Data.str(op, "workCentre")), Qty.text(Data.lng(op, "plannedMinutesMilli")), String.valueOf(Math.max(1, Data.lng(op, "persons"))), "[  ]"));
            if (!ops.isEmpty()) pdf.heading("Operations").table(List.of("No", "Work", "Work centre", "Minutes", "People", "Done"), new double[] {1, 6, 2, 1.5, 1, 1}, new boolean[] {true, false, false, true, true, false}, ops);
            List<List<String>> steps = new ArrayList<>();
            for (Map<String, Object> c : Data.lines(Data.mapOf("lines", o.data().get("checklistItems")))) steps.add(List.of(String.valueOf(Data.lng(c, "no")), String.valueOf(Data.str(c, "text")), Data.bool(c, "done") ? "[x]" : "[  ]"));
            if (!steps.isEmpty()) pdf.heading("Checklist").table(List.of("No", "Step", "Done"), new double[] {1, 8, 1}, new boolean[] {true, false, false}, steps);
        }
        List<List<String>> parts = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(o.data())) parts.add(List.of(String.valueOf(Data.str(l, "material")), Qty.text(Data.lng(l, "qtyMilli")), Qty.text(Data.lng(l, "issuedMilli")), String.valueOf(Data.str(o.data(), "storageLocation")), "[  ]"));
        if (!parts.isEmpty()) pdf.heading("Spare parts").table(List.of("Material", "Planned", "Issued", "Storage location", "Picked"), new double[] {3, 1.5, 1.5, 2, 1}, new boolean[] {false, true, true, false, false}, parts);
        return pdf.build();
    }
}
