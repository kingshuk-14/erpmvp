package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.OverheadApi;
import com.alphaxine.alphavyne.co.api.OverheadApi.Rule;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * PS-024 overhead surcharge on project cost. The rules are the Controlling overhead rules of object type PROJECT (CO-021, through {@link OverheadApi}); the percentage is the customer's (A-2175). A run is a true-up to a date
 * per leaf WBS element and rule: rate times the base to date less what the rule already charged, so late cost is charged by the next run and nothing twice. The charge is a project cost booking (PSCOST) on the element, so it
 * follows the same checks, budget control and settlement as any other project cost; the absorbing credit goes to the rule's credit cost centre. Controlling only. Behind co.overhead.enabled (default off).
 */
@Service
public class PsOverheadService {
    private final RecordStores stores;
    private final OverheadApi overhead;
    private final ProjectService projects;
    private final NumberingApi numbering;
    private final Clock clock;

    public PsOverheadService(RecordStores stores, OverheadApi overhead, ProjectService projects, NumberingApi numbering, Clock clock) { this.stores = stores; this.overhead = overhead; this.projects = projects; this.numbering = numbering; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    private Doc project(String n) { return store().find(PsDocTypes.PROJECT, n).orElseThrow(() -> new PlatformException.Invalid("Project " + n + " does not exist.")); }

    private static boolean inBase(Rule r, Doc a) {
        String el = Data.str(a.data(), "costElement");
        if (!r.baseElements().isEmpty()) return r.baseElements().contains(el);
        return Data.str(a.data(), "overheadRule") == null;
    }

    /** One line per leaf WBS element and rule with the base, the charge to date, what was charged before and the difference. */
    public Map<String, Object> calculate(String project, LocalDate to) {
        Doc prj = project(project);
        if (to == null) to = LocalDate.now(clock);
        List<Rule> rules = overhead.rules(prj.companyCode(), "PROJECT", to);
        Map<String, List<Doc>> byWbs = new LinkedHashMap<>();
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()).status("POSTED").limit(500_000))) if (!c.docDate().isAfter(to)) byWbs.computeIfAbsent(Data.str(c.data(), "wbs"), k -> new ArrayList<>()).add(c);
        List<Object> lines = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> el : Data.lines(prj.data())) {
            if (!Data.bool(el, "leaf")) continue;
            String wbs = Data.str(el, "wbs");
            List<Doc> postings = new ArrayList<>(byWbs.getOrDefault(wbs, List.of()));
            for (Rule r : rules) {
                long base = 0, applied = 0;
                for (Doc a : postings) {
                    if (inBase(r, a)) base += a.amount();
                    if (r.code().equals(Data.str(a.data(), "overheadRule"))) applied += a.amount();
                }
                long due = OverheadApi.surcharge(base, r.rateBp()), delta = due - applied;
                if (delta == 0 && base == 0) continue;
                lines.add(new LinkedHashMap<>(Data.mapOf("wbs", wbs, "rule", r.code(), "base", base, "rateBp", r.rateBp(), "due", due, "applied", applied, "charge", delta, "debitElement", r.debitElement())));
                total += delta;
                if (delta != 0) postings.add(new Doc(0, PsDocTypes.COST, "SIM", prj.companyCode(), "POSTED", null, to, prj.currency(), delta, new LinkedHashMap<>(Data.mapOf("costElement", r.debitElement(), "overheadRule", r.code())), "sim", null, "sim", null, 0));
            }
        }
        return Data.mapOf("project", prj.number(), "asOf", to.toString(), "currency", prj.currency(), "enabled", overhead.enabled(prj.companyCode()), "rules", (long) rules.size(), "lines", lines, "total", total);
    }

    public Doc beforeSave(Doc d, boolean creating) {
        Doc prj = project(Data.str(d.data(), "project"));
        if (!prj.companyCode().equals(d.companyCode())) throw new PlatformException.Invalid("The project belongs to company code " + prj.companyCode() + ".");
        return d.withCurrency(prj.currency());
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        if (!overhead.enabled(d.companyCode())) throw new PlatformException.Conflict("Overhead costing is switched off (co.overhead.enabled).");
        Doc prj = project(Data.str(d.data(), "project"));
        Map<String, Object> calc = calculate(prj.number(), d.docDate());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) (List<?>) calc.get("lines");
        if (lines.stream().allMatch(l -> Data.lng(l, "charge") == 0)) throw new PlatformException.Invalid("Nothing to charge: no rule applies, or everything up to " + d.docDate() + " is already charged.");
        Map<String, Rule> byCode = new LinkedHashMap<>();
        for (Rule r : overhead.rules(prj.companyCode(), "PROJECT", d.docDate())) byCode.put(r.code(), r);
        long total = 0;
        for (Map<String, Object> l : lines) {
            long charge = Data.lng(l, "charge");
            if (charge == 0) continue;
            Rule r = byCode.get(Data.str(l, "rule"));
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("project", prj.number()); data.put("wbs", Data.str(l, "wbs")); data.put("companyCode", prj.companyCode()); data.put("postingDate", d.docDate().toString()); data.put("amount", charge); data.put("currency", prj.currency());
            data.put("costElement", r.debitElement()); data.put("description", "Overhead " + r.code()); data.put("source", "OVERHEAD " + d.number()); data.put("overheadRule", r.code()); data.put("overheadRun", d.number());
            Instant now = Instant.now(clock);
            Doc probe = new Doc(0, PsDocTypes.COST, null, prj.companyCode(), "POSTED", null, d.docDate(), prj.currency(), charge, data, by.username(), now, by.username(), now, 0);
            Doc checked = projects.costBeforeSave(probe, by);
            if (!"POSTED".equals(checked.status())) throw new PlatformException.Invalid("The overhead would exceed the budget of WBS element " + Data.str(l, "wbs") + " (booked " + Data.lng(checked.data(), "actualAfter") + " against " + Data.lng(checked.data(), "budgetAtBooking") + "); nothing was charged.");
            Doc saved = store().insert(new Doc(0, PsDocTypes.COST, numbering.next("PS_" + PsDocTypes.COST, "*", 0), prj.companyCode(), "POSTED", null, d.docDate(), prj.currency(), charge, checked.data(), by.username(), now, by.username(), now, 0));
            projects.costPosted(saved, by.username());
            overhead.credit(r, prj.companyCode(), d.docDate(), -charge, prj.currency(), d.number(), "Overhead " + r.code() + " on project " + prj.number() + " " + Data.str(l, "wbs"), by.username());
            total += charge;
        }
        return d.put("total", total).put("charged", new ArrayList<Object>(lines)).put("currency", prj.currency());
    }

    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        String reason = Data.str(params, "reason");
        Doc prj = project(Data.str(d.data(), "project"));
        Map<String, Rule> byCode = new LinkedHashMap<>();
        for (Rule r : overhead.rules(prj.companyCode(), "PROJECT", null)) byCode.put(r.code(), r);
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("overheadRun", d.number()).status("POSTED").limit(100_000))) {
            store().update(new Doc(c.id(), c.kind(), c.number(), c.companyCode(), "REVERSED", c.partnerId(), c.docDate(), c.currency(), c.amount(), c.data(), c.createdBy(), c.createdAt(), by.username(), Instant.now(clock), c.version()));
            projects.costReversed(c, by.username());
            Rule r = byCode.get(Data.str(c.data(), "overheadRule"));
            if (r == null) throw new PlatformException.Conflict("Overhead rule " + Data.str(c.data(), "overheadRule") + " is no longer active; reactivate it to reverse run " + d.number() + ".");
            overhead.credit(r, c.companyCode(), LocalDate.now(clock), c.amount(), c.currency(), d.number() + "-REV", "Reversal of overhead " + d.number() + ": " + reason, by.username());
        }
        return d.put("reversalReason", reason).put("reversedBy", by.username());
    }
}
