package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B1 CRM rules and reads. Rules (sales process and stage fields, service lines, lead assignment) are behind switches that default to off and run only from the document hooks; reads (analytics,
 * duplicates, tasks) change nothing.
 */
@Service
public class CrmB1Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final java.util.function.Supplier<DocEngine> engines;

    @org.springframework.beans.factory.annotation.Autowired
    public CrmB1Service(RecordStores stores, ConfigApi config, @org.springframework.context.annotation.Lazy DocEngine engine) { this(stores, config, () -> engine); }

    /** For tests, where the engine is built after the hooks that use this service. */
    public CrmB1Service(RecordStores stores, ConfigApi config, java.util.function.Supplier<DocEngine> engines) { this.stores = stores; this.config = config; this.engines = engines; }

    private DocEngine engine() { return engines.get(); }

    private RecordStore crm() { return stores.of("crm"); }

    private Optional<Doc> ref(String kind, String code) { return code == null || code.isBlank() ? Optional.empty() : crm().find("ref." + kind, code); }

    // ---- CRM-016 sales process and stage rules, CRM-017 service lines ---------------------------------------------------------------------------

    /** After the base rules of an opportunity: process, stage membership, stage-required fields and service-line economics. Returns the opportunity (possibly with computed fields). */
    public Doc opportunity(Doc d) {
        if (config.bool(CrmB1.CFG_SERVICE_LINES, null)) d = serviceLines(d);
        if (config.bool(CrmB1.CFG_PROCESSES, null)) d = process(d);
        return d;
    }

    private Doc process(Doc d) {
        String proc = Data.str(d.data(), "salesProcess");
        String type = Data.str(d.data(), "oppType");
        if (proc == null && type != null) {
            proc = crm().list(RecordStore.Query.of("ref." + CrmB1.SALES_PROCESS).status("ACTIVE").limit(500)).stream().filter(p -> type.equals(Data.str(p.data(), "oppType"))).map(Doc::number).sorted().findFirst().orElse(null);
        }
        if (proc != null) {
            Doc p = ref(CrmB1.SALES_PROCESS, proc).orElse(null);
            if (p == null || !"ACTIVE".equals(p.status())) throw new PlatformException.Invalid("'" + proc + "' is not an active sales process.");
            d = d.put("salesProcess", proc);
        }
        Doc stage = ref(CrmDocTypes.PIPELINE_STAGE, Data.str(d.data(), "stage")).orElse(null);
        if (stage == null) return d;
        String belongs = Data.str(stage.data(), "process");
        if (belongs != null && !belongs.isBlank() && proc != null && !belongs.equals(proc)) throw new PlatformException.Invalid("Stage " + stage.number() + " belongs to sales process " + belongs + ", not to " + proc + ".");
        if (belongs != null && !belongs.isBlank() && proc == null) throw new PlatformException.Invalid("Stage " + stage.number() + " belongs to sales process " + belongs + "; set the sales process on the opportunity.");
        String req = Data.str(stage.data(), "requiredFields");
        if (req != null && !req.isBlank()) {
            List<String> missing = new ArrayList<>();
            for (String f : req.split(",")) {
                String n = f.trim();
                if (n.isEmpty()) continue;
                boolean ok = "lines".equals(n) ? !Data.lines(d.data()).isEmpty() : d.data().get(n) != null && !String.valueOf(d.data().get(n)).isBlank();
                if (!ok) missing.add(n);
            }
            if (!missing.isEmpty()) throw new PlatformException.Invalid("At stage " + stage.number() + " these fields are required: " + String.join(", ", missing) + ".");
        }
        return d;
    }

    private Doc serviceLines(Doc d) {
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.stream().noneMatch(l -> l.get("lineKind") != null || l.get("discountBp") != null)) return d;
        List<String> errors = new ArrayList<>();
        long oneTime = 0, monthly = 0, tcv = 0;
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            long gross = l.get("grossAmount") != null ? Data.lng(l, "grossAmount") : Data.lng(l, "netAmount");   // keep the undiscounted amount when the document is saved again
            long bp = l.get("discountBp") == null ? 0 : Data.lng(l, "discountBp");
            String kind = Data.str(l, "lineKind") == null ? "ONE_TIME" : Data.str(l, "lineKind");
            long months = l.get("periodMonths") == null ? 12 : Data.lng(l, "periodMonths");
            if (bp < 0 || bp > 10_000) errors.add("Line " + i + ": the discount must be between 0 and 10000 basis points.");
            if ("RECURRING".equals(kind) && (months <= 0 || months > 600)) errors.add("Line " + i + ": the term must be 1 to 600 months.");
            if (!errors.isEmpty()) continue;
            long net = gross - BigDecimal.valueOf(gross).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
            l.put("grossAmount", gross); l.put("discountAmount", gross - net); l.put("netAmount", net); l.put("lineKind", kind);
            if ("RECURRING".equals(kind)) { l.put("periodMonths", months); l.put("tcvAmount", Math.multiplyExact(net, months)); monthly += net; tcv += Math.multiplyExact(net, months); }
            else { l.put("tcvAmount", net); oneTime += net; tcv += net; }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("oneTimeAmount", oneTime); m.put("recurringMonthly", monthly); m.put("acv", Math.multiplyExact(monthly, 12L)); m.put("tcv", tcv);
        m.put("weightedAmount", Math.round(tcv * Data.lng(m, "probabilityBp") / 10000.0));
        return d.withData(m).withAmount(tcv);
    }

    // ---- CRM-013 lead assignment -----------------------------------------------------------------------------------------------------------------

    /** A new lead without an owner goes to the owner the first matching rule picks: fewest open leads, under the capacity. No match leaves the owner blank (the default owner rule then applies). */
    public Doc assignLead(Doc d, boolean creating) {
        if (!creating || !config.bool(CrmB1.CFG_ASSIGN, null) || (Data.str(d.data(), "owner") != null && !Data.str(d.data(), "owner").isBlank())) return d;
        String source = Data.str(d.data(), "source");
        List<Doc> rules = new ArrayList<>(crm().list(RecordStore.Query.of("ref." + CrmB1.LEAD_ASSIGN_RULE).status("ACTIVE").limit(500)));
        rules.sort(Comparator.<Doc, Long>comparing(r -> Data.lng(r.data(), "sequence")).thenComparing(Doc::number));
        Map<String, Long> open = new TreeMap<>();
        for (Doc l : crm().list(RecordStore.Query.of(CrmDocTypes.LEAD).limit(20000))) {
            if (!"NEW".equals(l.status()) && !"QUALIFIED".equals(l.status())) continue;
            String o = Data.str(l.data(), "owner");
            if (o != null) open.merge(o, 1L, Long::sum);
        }
        for (Doc r : rules) {
            String src = Data.str(r.data(), "source");
            if (src != null && !src.isBlank() && !src.equalsIgnoreCase(source)) continue;
            long cap = r.data().get("capacity") == null ? 0 : Data.lng(r.data(), "capacity");
            String best = null; long bestLoad = Long.MAX_VALUE;
            for (String o : String.valueOf(Data.str(r.data(), "owners")).split(",")) {
                String u = o.trim();
                if (u.isEmpty()) continue;
                long load = open.getOrDefault(u, 0L);
                if (cap > 0 && load >= cap) continue;
                if (load < bestLoad) { best = u; bestLoad = load; }
            }
            if (best != null) return d.put("owner", best).put("assignedByRule", r.number());
        }
        return d;
    }

    // ---- CRM-045 analytics ------------------------------------------------------------------------------------------------------------------------

    private static String day(Doc d) { return d.createdAt() == null ? null : d.createdAt().toString().substring(0, 10); }

    /** Funnel and KPIs for records created (leads, opportunities) or closed (won and lost) between two dates, inclusive. */
    public Map<String, Object> analytics(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        String f = from.toString(), t = to.toString();
        Map<String, Long> leadStatus = new TreeMap<>(), leadSource = new TreeMap<>();
        long leads = 0, converted = 0;
        for (Doc l : engine().list("crm", CrmDocTypes.LEAD, RecordStore.Query.of(CrmDocTypes.LEAD).limit(20000), by)) {
            String c = day(l);
            if (c == null || c.compareTo(f) < 0 || c.compareTo(t) > 0) continue;
            leads++; leadStatus.merge(l.status(), 1L, Long::sum); leadSource.merge(Data.str(l.data(), "source") == null ? "?" : Data.str(l.data(), "source"), 1L, Long::sum);
            if ("CONVERTED".equals(l.status())) converted++;
        }
        long won = 0, lost = 0, wonValue = 0, lostValue = 0, cycleDays = 0, cycleN = 0, open = 0, openValue = 0;
        Map<String, long[]> byStage = new TreeMap<>(), byOwner = new TreeMap<>();   // count, value | won, lost, wonValue
        for (Doc o : engine().list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(20000), by)) {
            String owner = Data.str(o.data(), "owner") == null ? (o.createdBy() == null ? "?" : o.createdBy()) : Data.str(o.data(), "owner");
            if ("OPEN".equals(o.status())) {
                open++; openValue += o.amount();
                long[] s = byStage.computeIfAbsent(Data.str(o.data(), "stageName") == null ? String.valueOf(Data.str(o.data(), "stage")) : Data.str(o.data(), "stageName"), k -> new long[2]); s[0]++; s[1] += o.amount();
                continue;
            }
            String closed = Data.str(o.data(), "closedAt");
            if (closed == null) closed = o.updatedAt() == null ? null : o.updatedAt().toString();
            if (closed == null || closed.substring(0, 10).compareTo(f) < 0 || closed.substring(0, 10).compareTo(t) > 0) continue;
            long[] ow = byOwner.computeIfAbsent(owner, k -> new long[3]);
            if ("WON".equals(o.status())) {
                won++; wonValue += o.amount(); ow[0]++; ow[2] += o.amount();
                String c = day(o);
                if (c != null) { cycleDays += ChronoUnit.DAYS.between(LocalDate.parse(c), LocalDate.parse(closed.substring(0, 10))); cycleN++; }
            } else if ("LOST".equals(o.status())) { lost++; lostValue += o.amount(); ow[1]++; }
        }
        List<Object> stages = new ArrayList<>(), owners = new ArrayList<>();
        byStage.forEach((k, v) -> stages.add(Data.mapOf("stage", k, "count", v[0], "value", v[1])));
        byOwner.forEach((k, v) -> owners.add(Data.mapOf("owner", k, "won", v[0], "lost", v[1], "wonValue", v[2], "winRateBp", v[0] + v[1] > 0 ? v[0] * 10_000 / (v[0] + v[1]) : null)));
        Map<String, Long> acts = new TreeMap<>();
        for (Doc a : engine().list("crm", CrmDocTypes.ACTIVITY, RecordStore.Query.of(CrmDocTypes.ACTIVITY).limit(20000), by)) {
            if (!"DONE".equals(a.status())) continue;
            String c = Data.str(a.data(), "completedAt");
            if (c == null || c.substring(0, 10).compareTo(f) < 0 || c.substring(0, 10).compareTo(t) > 0) continue;
            acts.merge((Data.str(a.data(), "completedBy") == null ? "?" : Data.str(a.data(), "completedBy")) + " / " + Data.str(a.data(), "type"), 1L, Long::sum);
        }
        List<Object> actRows = new ArrayList<>();
        acts.forEach((k, v) -> actRows.add(Data.mapOf("owner / type", k, "done", v)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", f); out.put("to", t);
        out.put("leads", leads); out.put("leadsConverted", converted); out.put("leadConversionBp", leads > 0 ? converted * 10_000 / leads : null);
        out.put("opportunitiesWon", won); out.put("opportunitiesLost", lost); out.put("winRateBp", won + lost > 0 ? won * 10_000 / (won + lost) : null);
        out.put("wonValue", wonValue); out.put("lostValue", lostValue); out.put("averageSalesCycleDays", cycleN > 0 ? cycleDays / cycleN : null);
        out.put("openOpportunities", open); out.put("openValue", openValue);
        out.put("note", "Values are in the currency of each opportunity and are added as entered: use it for one currency. Leads count by creation date, opportunities by the date won or lost, activities by completion date.");
        out.put("leadsByStatus", leadStatus.entrySet().stream().map(e -> Data.mapOf("status", e.getKey(), "count", e.getValue())).toList());
        out.put("leadsBySource", leadSource.entrySet().stream().map(e -> Data.mapOf("source", e.getKey(), "count", e.getValue())).toList());
        out.put("openByStage", stages); out.put("byOwner", owners); out.put("activitiesDone", actRows);
        return out;
    }

    // ---- CRM-007 duplicates -------------------------------------------------------------------------------------------------------------------------

    private static String norm(String s) { return s == null ? null : s.toLowerCase().replaceAll("[^a-z0-9]", ""); }

    private static String digits(String s) { String d = s == null ? "" : s.replaceAll("[^0-9]", ""); return d.length() < 7 ? null : d.substring(d.length() - 10 < 0 ? 0 : d.length() - 10); }

    /** Possible duplicates among live leads or contacts: the same e-mail, the same phone (last 10 digits) or the same name and organisation. Never merges anything by itself. */
    public Map<String, Object> duplicates(String kind, Principal by) {
        if (!CrmDocTypes.LEAD.equals(kind) && !CrmDocTypes.CONTACT.equals(kind)) throw new PlatformException.Invalid("kind must be LEAD or CONTACT.");
        String live1 = CrmDocTypes.LEAD.equals(kind) ? "NEW" : "ACTIVE", live2 = CrmDocTypes.LEAD.equals(kind) ? "QUALIFIED" : "ACTIVE";
        Map<String, List<Doc>> groups = new TreeMap<>();
        for (Doc d : engine().list("crm", kind, RecordStore.Query.of(kind).limit(20000), by)) {
            if (!live1.equals(d.status()) && !live2.equals(d.status())) continue;
            String email = Data.str(d.data(), "email"), phone = digits(Data.str(d.data(), "phone")), name = norm(Data.str(d.data(), "name")), org = norm(Data.str(d.data(), kind.equals(CrmDocTypes.LEAD) ? "organisation" : "customer"));
            if (email != null && !email.isBlank()) groups.computeIfAbsent("EMAIL " + email.trim().toLowerCase(), k -> new ArrayList<>()).add(d);
            if (phone != null) groups.computeIfAbsent("PHONE " + phone, k -> new ArrayList<>()).add(d);
            if (name != null && !name.isEmpty() && org != null && !org.isEmpty()) groups.computeIfAbsent("NAME " + name + " / " + org, k -> new ArrayList<>()).add(d);
        }
        List<Object> rows = new ArrayList<>();
        for (var e : groups.entrySet()) {
            if (e.getValue().stream().map(Doc::number).distinct().count() < 2) continue;
            String members = e.getValue().stream().map(d -> d.number() + " (" + Data.str(d.data(), "name") + ", " + d.status() + ")").distinct().reduce((a, b) -> a + "; " + b).orElse("");
            rows.add(Data.mapOf("match", e.getKey(), "records", (long) e.getValue().stream().map(Doc::number).distinct().count(), "members", members));
        }
        return Data.mapOf("kind", kind, "groups", (long) rows.size(), "rows", rows, "note", "A match is a hint, not a decision: review the records, then disqualify (lead) or deactivate (contact) the duplicate.");
    }

    // ---- CRM-027 due tasks ----------------------------------------------------------------------------------------------------------------------------

    /** Open activities due on or before the date, oldest first; {@code owner} (the person who created the activity) narrows it. */
    public Map<String, Object> dueTasks(LocalDate asOf, String owner, Principal by) {
        if (asOf == null) throw new PlatformException.Invalid("Give the date (asOf).");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc a : engine().list("crm", CrmDocTypes.ACTIVITY, RecordStore.Query.of(CrmDocTypes.ACTIVITY).status("OPEN").limit(20000), by)) {
            String due = Data.str(a.data(), "dueDate");
            if (due == null || due.compareTo(asOf.toString()) > 0) continue;
            if (owner != null && !owner.isBlank() && !owner.equals(a.createdBy())) continue;
            rows.add(Data.mapOf("activity", a.number(), "type", Data.str(a.data(), "type"), "subject", Data.str(a.data(), "subject"), "related", Data.str(a.data(), "relatedKind") + " " + Data.str(a.data(), "relatedNumber"),
                    "owner", a.createdBy(), "due", due, "daysOverdue", ChronoUnit.DAYS.between(LocalDate.parse(due), asOf)));
        }
        rows.sort(Comparator.<Map<String, Object>, String>comparing(r -> (String) r.get("due")).thenComparing(r -> (String) r.get("activity")));
        return Data.mapOf("asOf", asOf.toString(), "count", (long) rows.size(), "rows", rows);
    }
}
