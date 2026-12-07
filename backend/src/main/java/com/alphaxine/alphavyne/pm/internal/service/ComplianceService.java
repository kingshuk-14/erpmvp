package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Statutory and safety inspection tracking (PM-008), configuration only: the requirements (jurisdiction, equipment class, interval, authority, reference text) are
 * reference data entered by the customer's compliance owner; the product carries no regulatory rule. An inspection is recorded against an equipment and a requirement
 * that applies to it (jurisdiction and class match); the report shows, for every active equipment and applicable requirement, the last inspection, the next due date and the state.
 */
@Service
public class ComplianceService {
    private final RecordStores stores;
    private final Clock clock;

    public ComplianceService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private RecordStore store() { return stores.of("pm"); }

    private static String ref(String kind) { return "ref." + kind; }

    static boolean matches(String configured, String actual) { return configured == null || "*".equals(configured.trim()) || (actual != null && configured.trim().equalsIgnoreCase(actual.trim())); }

    boolean applies(Doc req, Doc eq) { return matches(Data.str(req.data(), "jurisdiction"), Data.str(eq.data(), "jurisdiction")) && matches(Data.str(req.data(), "equipmentClass"), Data.str(eq.data(), "category")); }

    public Doc beforeSave(Doc d) {
        Doc eq = store().find(PmDocTypes.EQUIPMENT, Data.str(d.data(), "equipment")).orElseThrow(() -> new PlatformException.Invalid("Equipment not found."));
        Doc req = store().find(ref(PmDocTypes.INSPECTION_REQUIREMENT), Data.str(d.data(), "requirement")).filter(r -> !"INACTIVE".equals(r.status())).orElseThrow(() -> new PlatformException.Invalid("Inspection requirement " + Data.str(d.data(), "requirement") + " not found or switched off."));
        List<String> errors = new ArrayList<>();
        if (!applies(req, eq)) errors.add("Requirement " + req.number() + " (jurisdiction " + Data.str(req.data(), "jurisdiction") + ", class " + Data.str(req.data(), "equipmentClass") + ") does not apply to equipment " + eq.number() + " (jurisdiction " + Data.str(eq.data(), "jurisdiction") + ", category " + Data.str(eq.data(), "category") + ").");
        LocalDate on = LocalDate.parse(Data.str(d.data(), "inspectedOn"));
        if (on.isAfter(LocalDate.now(clock))) errors.add("The inspection date is in the future.");
        if (Data.str(d.data(), "validUntil") != null && !LocalDate.parse(Data.str(d.data(), "validUntil")).isAfter(on)) errors.add("Valid-until must be after the inspection date.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        LocalDate next = Data.str(d.data(), "validUntil") != null ? LocalDate.parse(Data.str(d.data(), "validUntil")) : on.plusDays(Data.lng(req.data(), "intervalDays"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("nextDue", next.toString());
        return d.withData(m);
    }

    /** One row per active equipment and applicable requirement. */
    public Map<String, Object> report(LocalDate asOf, String jurisdiction, String state) {
        LocalDate today = asOf == null ? LocalDate.now(clock) : asOf;
        List<Doc> reqs = store().list(RecordStore.Query.of(ref(PmDocTypes.INSPECTION_REQUIREMENT)).status("ACTIVE").limit(5000));
        List<Doc> inspections = store().list(RecordStore.Query.of(PmDocTypes.STATINSPECTION).limit(100000));
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> counts = new TreeMap<>();
        for (Doc eq : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).status("ACTIVE").limit(100000))) {
            if (jurisdiction != null && !jurisdiction.isBlank() && !jurisdiction.equalsIgnoreCase(Data.str(eq.data(), "jurisdiction"))) continue;
            for (Doc req : reqs) {
                if (!applies(req, eq)) continue;
                Optional<Doc> last = inspections.stream().filter(i -> eq.number().equals(Data.str(i.data(), "equipment")) && req.number().equals(Data.str(i.data(), "requirement")))
                        .max(Comparator.comparing((Doc i) -> Data.str(i.data(), "inspectedOn")).thenComparing(Doc::number));
                long warn = Data.lng(req.data(), "warnDays");
                String st;
                LocalDate next = null;
                if (last.isEmpty()) st = "NEVER_INSPECTED";
                else {
                    next = LocalDate.parse(Data.str(last.get().data(), "nextDue"));
                    if ("FAILED".equals(Data.str(last.get().data(), "outcome"))) st = "FAILED";
                    else if (next.isBefore(today)) st = "OVERDUE";
                    else if (!next.minusDays(warn).isAfter(today)) st = "DUE_SOON";
                    else st = "COMPLIANT";
                }
                if (state != null && !state.isBlank() && !state.equals(st)) continue;
                counts.merge(st, 1L, Long::sum);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("equipment", eq.number()); r.put("name", Data.str(eq.data(), "name")); r.put("category", Data.str(eq.data(), "category")); r.put("jurisdiction", Data.str(eq.data(), "jurisdiction"));
                r.put("requirement", req.number()); r.put("requirementName", Data.str(req.data(), "name")); r.put("authority", Data.str(req.data(), "authority")); r.put("mandatory", Data.bool(req.data(), "mandatory"));
                r.put("lastInspection", last.map(i -> Data.str(i.data(), "inspectedOn")).orElse(null)); r.put("outcome", last.map(i -> Data.str(i.data(), "outcome")).orElse(null)); r.put("nextDue", next == null ? null : next.toString()); r.put("state", st);
                rows.add(r);
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("nextDue") == null ? "0000" : r.get("nextDue"))).thenComparing(r -> String.valueOf(r.get("equipment"))));
        long nonCompliant = rows.stream().filter(r -> Boolean.TRUE.equals(r.get("mandatory")) && List.of("OVERDUE", "FAILED", "NEVER_INSPECTED").contains(r.get("state"))).count();
        return Data.mapOf("asOf", today.toString(), "rows", rows, "counts", new LinkedHashMap<>(counts), "mandatoryNonCompliant", nonCompliant);
    }
}
