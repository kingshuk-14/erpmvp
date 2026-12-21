package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Wave B2 CRM rules and reads: win/loss (CRM-019), opportunity team and sales credit (CRM-018), ticket classification (CRM-035), satisfaction results (CRM-040), record-level visibility (CRM-047) and field history
 * (CRM-051). Rules run from the document hooks and only while their switch is on; the reads change nothing and list only the records the caller may see.
 */
@Service
public class CrmB2Service {
    private static final List<String> DEFAULT_HISTORY = List.of("name", "owner", "stage", "expectedClose", "estimatedValue", "priority", "assignee", "category", "ticketKind", "competitor", "lossReasonCode", "source", "forecastCategory");
    private final RecordStores stores;
    private final ConfigApi config;
    private final Supplier<DocEngine> engines;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public CrmB2Service(RecordStores stores, ConfigApi config, @org.springframework.context.annotation.Lazy DocEngine engine, Clock clock) { this(stores, config, () -> engine, clock); }

    /** For tests, where the engine is built after the hooks that use this service. */
    public CrmB2Service(RecordStores stores, ConfigApi config, Supplier<DocEngine> engines, Clock clock) { this.stores = stores; this.config = config; this.engines = engines; this.clock = clock; }

    private RecordStore crm() { return stores.of("crm"); }

    private DocEngine engine() { return engines.get(); }

    private Doc activeRef(String kind, String code, String what) {
        Doc r = code == null || code.isBlank() ? null : crm().find("ref." + kind, code.trim().toUpperCase(java.util.Locale.ROOT)).orElse(null);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid(what + " '" + code + "' does not exist or is not active.");
        return r;
    }

    // ---- CRM-051 field history ---------------------------------------------------------------------------------------------------------------

    private Set<String> tracked() {
        String s = config.string(CrmB2.CFG_HISTORY_FIELDS, null);
        return s == null || s.isBlank() ? Set.copyOf(DEFAULT_HISTORY) : Set.copyOf(java.util.Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList());
    }

    /** Adds to the record's history the tracked fields that differ from the stored copy (and the status). Edits that change nothing add nothing. */
    @SuppressWarnings("unchecked")
    public Doc withHistory(Doc neu, Doc old, Principal by) {
        if (!config.bool(CrmB2.CFG_HISTORY, null) || old == null) return neu;
        List<Map<String, Object>> h = neu.data().get("history") instanceof List<?> l ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>(old.data().get("history") instanceof List<?> l2 ? (List<Map<String, Object>>) l2 : List.of());
        String at = Instant.now(clock).toString(), who = by == null ? "system" : by.username();
        if (!java.util.Objects.equals(old.status(), neu.status())) h.add(Data.mapOf("at", at, "by", who, "field", "status", "from", old.status(), "to", neu.status()));
        for (String f : new java.util.TreeSet<>(tracked())) {
            Object a = old.data().get(f), b = neu.data().get(f);
            if (!java.util.Objects.equals(a == null ? null : String.valueOf(a), b == null ? null : String.valueOf(b))) h.add(Data.mapOf("at", at, "by", who, "field", f, "from", a == null ? null : String.valueOf(a), "to", b == null ? null : String.valueOf(b)));
        }
        if (h.size() > 500) h = new ArrayList<>(h.subList(h.size() - 500, h.size()));
        return neu.put("history", h);
    }

    /** A transition: the action taken and the status it left, plus the tracked fields it changed (the engine sets the new status after the hook runs). */
    public Doc withTransitionHistory(Doc neu, Doc old, String action, Principal by) {
        if (!config.bool(CrmB2.CFG_HISTORY, null)) return neu;
        Doc x = withHistory(neu, old, by);
        @SuppressWarnings("unchecked") List<Map<String, Object>> h = new ArrayList<>(x.data().get("history") instanceof List<?> l ? (List<Map<String, Object>>) l : List.of());
        h.add(Data.mapOf("at", Instant.now(clock).toString(), "by", by == null ? "system" : by.username(), "field", "transition", "from", old.status(), "to", action));
        return x.put("history", h);
    }

    /** On an edit of a draft: the stored copy to compare with. */
    public Doc withHistoryOnEdit(Doc neu, boolean creating, Principal by) {
        if (creating || !config.bool(CrmB2.CFG_HISTORY, null)) return neu;
        return withHistory(neu, crm().find(neu.kind(), neu.number()).orElse(null), by);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> history(String kind, String number, Principal by) {
        if (!Set.of(CrmDocTypes.LEAD, CrmDocTypes.OPPORTUNITY, CrmDocTypes.TICKET).contains(kind)) throw new PlatformException.Invalid("History is kept for LEAD, OPPORTUNITY and TICKET.");
        Doc d = engine().get("crm", kind, number, by);   // the engine applies record-level visibility
        List<Object> rows = new ArrayList<>(d.data().get("history") instanceof List<?> l ? (List<Object>) l : List.of());
        java.util.Collections.reverse(rows);
        return Data.mapOf("kind", kind, "number", number, "enabled", config.bool(CrmB2.CFG_HISTORY, null), "rows", rows, "note", "Newest first. Only changes made while crm.history.enabled is on are kept (the last 500).");
    }

    // ---- CRM-019 win/loss --------------------------------------------------------------------------------------------------------------------

    /** The opportunity as it is lost: the reason code and competitor from the action's parameters are checked and kept. */
    public Doc lose(Doc d, Map<String, Object> params) {
        if (!config.bool(CrmB2.CFG_WINLOSS, null)) return d;
        String reason = Data.str(params, "lossReasonCode"), competitor = Data.str(params, "competitor") != null ? Data.str(params, "competitor") : Data.str(d.data(), "competitor");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("Give the loss reason (lossReasonCode): crm.winloss.required is on.");
        Doc r = activeRef(CrmB2.LOSS_REASON, reason, "Loss reason");
        Doc out = d.put("lossReasonCode", r.number()).put("lossReasonGroup", Data.str(r.data(), "reasonGroup"));
        if (competitor != null && !competitor.isBlank()) out = out.put("competitor", activeRef(CrmB2.COMPETITOR, competitor, "Competitor").number());
        return out;
    }

    /** Competitor and reason checks of an open opportunity that names a competitor. */
    public Doc opportunityBeforeSave(Doc d) {
        if (!config.bool(CrmB2.CFG_WINLOSS, null)) return d;
        String c = Data.str(d.data(), "competitor");
        if (c != null && !c.isBlank()) d = d.put("competitor", activeRef(CrmB2.COMPETITOR, c, "Competitor").number());
        return d;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> winLoss(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        Map<String, long[]> byReason = new TreeMap<>(), byCompetitor = new TreeMap<>();   // lost count, lost value, won count, won value
        long wins = 0, losses = 0, lossesWithoutReason = 0;
        for (Doc o : engine().list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(50000), by)) {
            if (!"WON".equals(o.status()) && !"LOST".equals(o.status())) continue;
            String closed = Data.str(o.data(), "closedAt") != null ? Data.str(o.data(), "closedAt") : o.updatedAt() == null ? null : o.updatedAt().toString();
            if (closed == null || closed.substring(0, 10).compareTo(from.toString()) < 0 || closed.substring(0, 10).compareTo(to.toString()) > 0) continue;
            String comp = Data.str(o.data(), "competitor");
            if ("WON".equals(o.status())) { wins++; if (comp != null) { long[] c = byCompetitor.computeIfAbsent(comp, k -> new long[4]); c[2]++; c[3] += o.amount(); } continue; }
            losses++;
            String reason = Data.str(o.data(), "lossReasonCode");
            if (reason == null) lossesWithoutReason++;
            long[] r = byReason.computeIfAbsent(reason == null ? "(no reason code)" : reason, k -> new long[2]); r[0]++; r[1] += o.amount();
            if (comp != null) { long[] c = byCompetitor.computeIfAbsent(comp, k -> new long[4]); c[0]++; c[1] += o.amount(); }
        }
        List<Object> reasons = new ArrayList<>(), comps = new ArrayList<>();
        final long lostTotal = losses;
        byReason.forEach((k, v) -> reasons.add(Data.mapOf("reason", k, "lost", v[0], "lostValue", v[1], "shareBp", lostTotal == 0 ? null : v[0] * 10_000 / lostTotal)));
        byCompetitor.forEach((k, v) -> comps.add(Data.mapOf("competitor", k, "lostTo", v[0], "lostValue", v[1], "wonAgainst", v[2], "wonValue", v[3], "winRateBp", v[0] + v[2] == 0 ? null : v[2] * 10_000 / (v[0] + v[2]))));
        return Data.mapOf("from", from.toString(), "to", to.toString(), "won", wins, "lost", losses, "winRateBp", wins + losses == 0 ? null : wins * 10_000 / (wins + losses), "lossesWithoutReasonCode", lossesWithoutReason, "byReason", reasons, "byCompetitor", comps,
                "note", "Values are in the currency of each opportunity and are added as entered. 'Lost to' counts opportunities lost with that competitor named; 'won against' counts won opportunities that named it.");
    }

    // ---- CRM-018 team and credit ---------------------------------------------------------------------------------------------------------------

    public Doc teamBeforeSave(Doc d, boolean creating) {
        if (!config.bool(CrmB2.CFG_TEAM, null)) throw new PlatformException.Invalid("Opportunity teams are not switched on (crm.opportunity.team_enabled).");
        String opp = Data.str(d.data(), "opportunity"), user = Data.str(d.data(), "user");
        Doc o = crm().find(CrmDocTypes.OPPORTUNITY, opp).orElseThrow(() -> new PlatformException.Invalid("Opportunity " + opp + " does not exist."));
        List<String> errors = new ArrayList<>();
        long share = Data.lng(d.data(), "splitBp");
        if (share < 0 || share > 10_000) errors.add("The share must be between 0 and 10000 basis points.");
        if ("LOST".equals(o.status())) errors.add("Opportunity " + opp + " is lost; its team cannot change.");
        long others = 0;
        for (Doc t : crm().list(RecordStore.Query.of(CrmB2.OPP_TEAM).status("ACTIVE").data("opportunity", opp).limit(500))) {
            if (t.number().equals(d.number())) continue;
            if (user != null && user.equals(Data.str(t.data(), "user"))) errors.add(user + " is already on the team of " + opp + ".");
            others += Data.lng(t.data(), "splitBp");
        }
        if (others + share > 10_000) errors.add("The shares of the team would total " + (others + share) + " basis points; the most is 10000 (the owner keeps the rest).");
        String owner = Data.str(o.data(), "owner");
        if (owner != null && owner.equals(user)) errors.add(user + " is the owner of the opportunity; the owner is not added to the team (the owner keeps the rest of the credit).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Sales credit of won opportunities closed in the range: each team member gets the share of the value, the owner the rest. */
    public Map<String, Object> salesCredit(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        Map<String, Long> credit = new TreeMap<>();
        Map<String, Long> deals = new TreeMap<>();
        long total = 0, check = 0;
        for (Doc o : engine().list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).status("WON").limit(50000), by)) {
            String closed = Data.str(o.data(), "closedAt") != null ? Data.str(o.data(), "closedAt") : o.updatedAt() == null ? null : o.updatedAt().toString();
            if (closed == null || closed.substring(0, 10).compareTo(from.toString()) < 0 || closed.substring(0, 10).compareTo(to.toString()) > 0) continue;
            long value = o.amount(), given = 0;
            String owner = Data.str(o.data(), "owner") == null ? (o.createdBy() == null ? "?" : o.createdBy()) : Data.str(o.data(), "owner");
            for (Doc t : crm().list(RecordStore.Query.of(CrmB2.OPP_TEAM).data("opportunity", o.number()).limit(500))) {
                if ("ENDED".equals(t.status()) && Data.str(t.data(), "endedAt") == null) continue;
                long part = value * Data.lng(t.data(), "splitBp") / 10_000;
                String u = Data.str(t.data(), "user");
                credit.merge(u, part, Long::sum); deals.merge(u, 1L, Long::sum); given += part;
            }
            credit.merge(owner, value - given, Long::sum); deals.merge(owner, 1L, Long::sum);
            total += value; check += value;
        }
        List<Object> rows = new ArrayList<>();
        credit.forEach((u, v) -> rows.add(Data.mapOf("user", u, "credit", v, "deals", deals.get(u))));
        long sum = credit.values().stream().mapToLong(Long::longValue).sum();
        return Data.mapOf("from", from.toString(), "to", to.toString(), "wonValue", total, "creditedTotal", sum, "balanced", sum == check, "rows", rows,
                "note", "Credit is whole minor units: a share is rounded down and the owner takes the remainder, so the credit always adds up to the won value. Values are in each opportunity's currency, added as entered.");
    }

    // ---- CRM-035 classification, CRM-040 satisfaction ------------------------------------------------------------------------------------------

    public Doc ticketBeforeSave(Doc d) {
        String cat = Data.str(d.data(), "category"), sub = Data.str(d.data(), "subCategory");
        if (cat == null && sub == null) return d;
        if (!config.bool(CrmB2.CFG_CLASSIFY, null)) return d;
        if (cat != null) d = d.put("category", activeRef(CrmB2.TICKET_CATEGORY, cat, "Category").number());
        if (sub != null) {
            Doc s = activeRef(CrmB2.TICKET_CATEGORY, sub, "Sub-category");
            if (cat == null || !cat.trim().equalsIgnoreCase(Data.str(s.data(), "parent"))) throw new PlatformException.Invalid("Sub-category " + s.number() + " does not belong to category " + cat + ".");
            d = d.put("subCategory", s.number());
        }
        return d;
    }

    /** A ticket may be resolved only when classified, while crm.ticket.classification_required is on. */
    public Doc ticketTransition(Doc d, String action, Map<String, Object> params) {
        if (!config.bool(CrmB2.CFG_CLASSIFY, null) || !"resolve".equals(action)) return d;
        List<String> missing = new ArrayList<>();
        if (Data.str(d.data(), "category") == null) missing.add("category");
        if (Data.str(d.data(), "ticketKind") == null) missing.add("ticketKind");
        if (!missing.isEmpty()) throw new PlatformException.Invalid("Classify the ticket before resolving it: " + String.join(", ", missing) + " missing.");
        return d;
    }

    public Doc csatBeforeSave(Doc d) {
        if (!config.bool(CrmB2.CFG_CSAT, null)) throw new PlatformException.Invalid("Customer satisfaction results are not switched on (crm.csat.enabled).");
        String tn = Data.str(d.data(), "ticket");
        Doc t = crm().find(CrmDocTypes.TICKET, tn).orElseThrow(() -> new PlatformException.Invalid("Ticket " + tn + " does not exist."));
        List<String> errors = new ArrayList<>();
        long score = Data.lng(d.data(), "score");
        if (score < 1 || score > 5) errors.add("The score is 1 to 5.");
        if (!"RESOLVED".equals(t.status()) && !"CLOSED".equals(t.status())) errors.add("Ticket " + tn + " is " + t.status() + "; a survey result is recorded once it is resolved or closed.");
        for (Doc o : crm().list(RecordStore.Query.of(CrmB2.CSAT).data("ticket", tn).limit(10))) if (!o.number().equals(d.number())) errors.add("Ticket " + tn + " already has a survey result (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc out = d.put("assignee", Data.str(t.data(), "assignee")).put("category", Data.str(t.data(), "category"));
        return Data.str(d.data(), "customer") == null && t.partnerId() != null ? out.withPartner(t.partnerId()).put("customer", t.partnerId()) : out;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> ticketAnalysis(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        Map<String, Long> byCat = new TreeMap<>(), byKind = new TreeMap<>(), byCause = new TreeMap<>(), byProduct = new TreeMap<>();
        long n = 0, unclassified = 0;
        for (Doc t : engine().list("crm", CrmDocTypes.TICKET, RecordStore.Query.of(CrmDocTypes.TICKET).limit(50000), by)) {
            String c = t.createdAt() == null ? null : t.createdAt().toString().substring(0, 10);
            if (c == null || c.compareTo(from.toString()) < 0 || c.compareTo(to.toString()) > 0) continue;
            n++;
            String cat = Data.str(t.data(), "category"), kind = Data.str(t.data(), "ticketKind");
            if (cat == null || kind == null) unclassified++;
            byCat.merge(cat == null ? "(none)" : cat, 1L, Long::sum); byKind.merge(kind == null ? "(none)" : kind, 1L, Long::sum);
            if (Data.str(t.data(), "rootCause") != null) byCause.merge(Data.str(t.data(), "rootCause"), 1L, Long::sum);
            if (Data.str(t.data(), "product") != null) byProduct.merge(Data.str(t.data(), "product"), 1L, Long::sum);
        }
        return Data.mapOf("from", from.toString(), "to", to.toString(), "tickets", n, "unclassified", unclassified, "byCategory", rows("category", byCat), "byKind", rows("kind", byKind), "byRootCause", rows("rootCause", byCause), "byProduct", rows("product", byProduct));
    }

    private static List<Object> rows(String key, Map<String, Long> m) { List<Object> out = new ArrayList<>(); m.forEach((k, v) -> out.add(Data.mapOf(key, k, "tickets", v))); return out; }

    public Map<String, Object> csat(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        long n = 0, sum = 0, promoters = 0, detractors = 0;
        long[] dist = new long[5];
        Map<String, long[]> byAgent = new TreeMap<>(), byCategory = new TreeMap<>();
        for (Doc s : engine().list("crm", CrmB2.CSAT, RecordStore.Query.of(CrmB2.CSAT).limit(50000), by)) {
            String c = s.createdAt() == null ? null : s.createdAt().toString().substring(0, 10);
            if (c == null || c.compareTo(from.toString()) < 0 || c.compareTo(to.toString()) > 0) continue;
            long sc = Data.lng(s.data(), "score");
            n++; sum += sc; dist[(int) sc - 1]++;
            if (sc >= 4) promoters++; else if (sc <= 2) detractors++;
            long[] a = byAgent.computeIfAbsent(Data.str(s.data(), "assignee") == null ? "(unassigned)" : Data.str(s.data(), "assignee"), k -> new long[2]); a[0]++; a[1] += sc;
            long[] g = byCategory.computeIfAbsent(Data.str(s.data(), "category") == null ? "(none)" : Data.str(s.data(), "category"), k -> new long[2]); g[0]++; g[1] += sc;
        }
        List<Object> agents = new ArrayList<>(), cats = new ArrayList<>();
        byAgent.forEach((k, v) -> agents.add(Data.mapOf("agent", k, "surveys", v[0], "averageHundredths", v[1] * 100 / v[0])));
        byCategory.forEach((k, v) -> cats.add(Data.mapOf("category", k, "surveys", v[0], "averageHundredths", v[1] * 100 / v[0])));
        return Data.mapOf("from", from.toString(), "to", to.toString(), "surveys", n, "averageHundredths", n == 0 ? null : sum * 100 / n, "satisfiedBp", n == 0 ? null : promoters * 10_000 / n, "dissatisfiedBp", n == 0 ? null : detractors * 10_000 / n,
                "score1", dist[0], "score2", dist[1], "score3", dist[2], "score4", dist[3], "score5", dist[4], "byAgent", agents, "byCategory", cats,
                "note", "Average in hundredths (412 = 4.12). Satisfied = score 4 or 5, dissatisfied = 1 or 2. This is a satisfaction score, not a net promoter score.");
    }

    // ---- CRM-047 record-level visibility -------------------------------------------------------------------------------------------------------

    /** Own (owner, creator, assignee), team (opportunity team, account team) or all (crm.access.all). With the switch off every record is visible. */
    public boolean visible(Doc d, Principal by) {
        if (by == null || !config.bool(CrmB2.CFG_RECORD_ACCESS, null) || by.has(CrmB2.P_ACCESS_ALL)) return true;
        String u = by.username();
        if (u.equals(Data.str(d.data(), "owner")) || u.equals(d.createdBy()) || u.equals(Data.str(d.data(), "assignee"))) return true;
        if (CrmDocTypes.OPPORTUNITY.equals(d.kind()))
            for (Doc t : crm().list(RecordStore.Query.of(CrmB2.OPP_TEAM).status("ACTIVE").data("opportunity", d.number()).limit(500))) if (u.equals(Data.str(t.data(), "user"))) return true;
        String customer = d.partnerId() != null ? d.partnerId() : Data.str(d.data(), "customer");
        if (customer != null)
            for (Doc t : crm().list(RecordStore.Query.of(CrmA1Types.ACCOUNT_TEAM).status("ACTIVE").data("customer", customer).limit(500))) if (u.equals(Data.str(t.data(), "user"))) return true;
        return false;
    }
}
