package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * CO-016 and CO-022: allocation cycles with several senders, a cost element range and the shares by weight, percent, fixed amount or statistical key figure; test runs that compute the postings without
 * writing anything; and allocation sequences with their period-end check. A cycle that uses none of the new options still runs through the original code, unchanged.
 */
@Service
public class AllocationExtService {
    private final RecordStores stores;
    private final CostingService costing;
    private final StatKeyService stats;
    private final OrgDirectory org;

    public AllocationExtService(RecordStores stores, CostingService costing, StatKeyService stats, OrgDirectory org) { this.stores = stores; this.costing = costing; this.stats = stats; this.org = org; }

    private RecordStore store() { return stores.of("co"); }

    public record Move(String sender, String costCentre, String costElement, long amount) {}

    /** What a run of the cycle would post for a period: the moves (credits at the sender, debits at the receivers) and the reasons anything was left out. Nothing is written. */
    public record Plan(String cycle, String period, List<Move> moves, List<String> notes, long allocated) {}

    public boolean applies(Doc cycle) {
        String basis = Data.str(cycle.data(), "basis");
        return "REPOSTING".equals(Data.str(cycle.data(), "method")) || (basis != null && !"WEIGHT".equals(basis)) || Data.str(cycle.data(), "additionalSenders") != null || Data.str(cycle.data(), "elementFrom") != null || Data.str(cycle.data(), "elementTo") != null;
    }

    Doc cycleOf(Doc run) { return store().find(CoDocTypes.CYCLE, Data.str(run.data(), "cycle")).orElseThrow(() -> new PlatformException.Invalid("Allocation cycle not found.")); }

    private static LocalDate[] bounds(String period) {
        try { YearMonth m = YearMonth.parse(period); return new LocalDate[] {m.atDay(1), m.atEndOfMonth()}; }
        catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("The period must look like 2026-11."); }
    }

    private long[] shares(Doc cycle, String company, String period, long total, List<Map<String, Object>> receivers, List<String> notes) {
        String basis = Data.str(cycle.data(), "basis") == null ? "WEIGHT" : Data.str(cycle.data(), "basis");
        int n = receivers.size();
        long[] out = new long[n];
        if ("FIXED".equals(basis)) {
            long sum = 0;
            for (int i = 0; i < n; i++) { out[i] = Data.lng(receivers.get(i), "fixedAmount"); sum += out[i]; }
            if (sum > total) throw new PlatformException.Invalid("The fixed amounts of " + cycle.number() + " (" + sum + ") exceed what the sender holds (" + total + "); nothing was allocated.");
            return out;
        }
        long[] w = new long[n];
        long tw = 0;
        for (int i = 0; i < n; i++) {
            if ("STAT_KEY".equals(basis)) {
                String cc = Data.str(receivers.get(i), "receiverCostCentre");
                w[i] = stats.value(company, period, Data.str(cycle.data(), "statKey"), cc).orElse(0L);
                if (w[i] == 0) notes.add("Receiver " + cc + " has no posted " + Data.str(cycle.data(), "statKey") + " value for " + period + " and receives nothing.");
            } else w[i] = Data.lng(receivers.get(i), "weight");
            tw += w[i];
        }
        if (tw <= 0) throw new PlatformException.Invalid("No receiver of " + cycle.number() + " has a share in " + period + (basis.equals("STAT_KEY") ? " (post the statistical key figure values first)" : "") + "; nothing was allocated.");
        long left = total;
        int last = -1;
        for (int i = 0; i < n; i++) if (w[i] > 0) last = i;
        for (int i = 0; i < n; i++) {
            if (w[i] <= 0) continue;
            long s = i == last ? left : BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(w[i])).divide(BigDecimal.valueOf(tw), 0, RoundingMode.HALF_UP).longValueExact();
            out[i] = s; left -= s;
        }
        return out;
    }

    public Plan plan(Doc cycle, String company, String period) {
        if (!"ACTIVE".equals(cycle.status())) throw new PlatformException.Invalid("Allocation cycle " + cycle.number() + " is switched off.");
        LocalDate[] b = bounds(period);
        boolean distribution = "DISTRIBUTION".equals(Data.str(cycle.data(), "method")) || "REPOSTING".equals(Data.str(cycle.data(), "method"));
        String from = Data.str(cycle.data(), "elementFrom"), to = Data.str(cycle.data(), "elementTo");
        List<String> senders = new ArrayList<>(List.of(Data.str(cycle.data(), "senderCostCentre")));
        if (Data.str(cycle.data(), "additionalSenders") != null) for (String s : Data.str(cycle.data(), "additionalSenders").split(",")) if (!s.trim().isEmpty()) senders.add(s.trim());
        List<Map<String, Object>> receivers = Data.lines(cycle.data());
        List<Move> moves = new ArrayList<>(); List<String> notes = new ArrayList<>(); long allocated = 0;
        for (String sender : senders) {
            Map<String, Long> byElement = new TreeMap<>();
            for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").data("costCentre", sender).limit(50000))) {
                if (a.docDate().isBefore(b[0]) || a.docDate().isAfter(b[1])) continue;
                String el = Data.str(a.data(), "costElement");
                if (el == null || (from != null && el.compareTo(from) < 0) || (to != null && el.compareTo(to) > 0)) continue;
                if (distribution && el.startsWith("ALLOCATION_")) continue;
                byElement.merge(el, a.amount(), Long::sum);
            }
            if (distribution) {
                long moved = 0;
                for (Map.Entry<String, Long> e : byElement.entrySet()) {
                    if (e.getValue() <= 0) continue;
                    long[] sh = shares(cycle, company, period, e.getValue(), receivers, notes); long sum = 0;
                    for (int i = 0; i < sh.length; i++) if (sh[i] != 0) { moves.add(new Move(sender, Data.str(receivers.get(i), "receiverCostCentre"), e.getKey(), sh[i])); sum += sh[i]; }
                    moves.add(new Move(sender, sender, e.getKey(), -sum)); moved += sum;
                }
                if (moved == 0) notes.add("Cost centre " + sender + " has no cost elements with a positive balance in " + period + " inside the range.");
                allocated += moved;
            } else {
                long total = byElement.values().stream().mapToLong(Long::longValue).sum();
                if (total <= 0) { notes.add("Cost centre " + sender + " has no costs to allocate in " + period + " inside the range (balance " + total + ")."); continue; }
                long[] sh = shares(cycle, company, period, total, receivers, notes); long sum = 0;
                for (int i = 0; i < sh.length; i++) if (sh[i] != 0) { moves.add(new Move(sender, Data.str(receivers.get(i), "receiverCostCentre"), "ALLOCATION_IN", sh[i])); sum += sh[i]; }
                moves.add(new Move(sender, sender, "ALLOCATION_OUT", -sum)); allocated += sum;
            }
        }
        return new Plan(cycle.number(), period, moves, notes, allocated);
    }

    /** Test run: the plan of a cycle for a period as plain data. Writes nothing. Works for every cycle, also one that does not use the new options. */
    public Map<String, Object> testRun(String cycleNumber, String company, String period) {
        Doc cycle = store().find(CoDocTypes.CYCLE, cycleNumber).orElseThrow(() -> new PlatformException.NotFound("Allocation cycle " + cycleNumber + " does not exist."));
        Plan p = plan(cycle, company, period);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Move m : p.moves()) rows.add(Data.mapOf("sender", m.sender(), "costCentre", m.costCentre(), "costElement", m.costElement(), "amount", m.amount()));
        long net = p.moves().stream().mapToLong(Move::amount).sum();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("cycle", p.cycle()); out.put("period", period); out.put("moves", rows); out.put("allocated", p.allocated()); out.put("net", net); out.put("notes", p.notes()); out.put("posted", false);
        return out;
    }

    public Doc execute(Doc run, String actor) {
        Doc cycle = cycleOf(run);
        String period = Data.str(run.data(), "period");
        for (Doc other : store().list(RecordStore.Query.of(CoDocTypes.RUN).status("EXECUTED").limit(2000)))
            if (!other.number().equals(run.number()) && cycle.number().equals(Data.str(other.data(), "cycle")) && period.equals(Data.str(other.data(), "period")) && run.companyCode().equals(other.companyCode()))
                throw new PlatformException.Conflict("Cycle " + cycle.number() + " was already executed for " + period + " (" + other.number() + "); reverse that run first.");
        Plan p = plan(cycle, run.companyCode(), period);
        if (p.allocated() == 0) throw new PlatformException.Invalid("Nothing to allocate in " + period + ": " + String.join(" ", p.notes()));
        String currency = org.companyCurrency(run.companyCode()).orElse("INR");
        LocalDate date = LocalDate.parse(Data.str(run.data(), "postingDate"));
        String source = "co:" + run.number();
        List<String> created = new ArrayList<>();
        for (Move m : p.moves()) {
            if (m.amount() == 0) continue;
            String text = m.amount() < 0 ? "Allocated by " + cycle.number() + " for " + period : "Allocation from " + m.sender() + " (" + cycle.number() + ")";
            created.add(costing.postAllocationActual(m.costCentre(), run.companyCode(), date, m.costElement(), m.amount(), currency, source, text, actor, null).number());
        }
        Map<String, Object> d = new LinkedHashMap<>(run.data()); d.put("allocated", p.allocated()); d.put("actuals", created);
        return run.withData(d).withAmount(p.allocated());
    }

    // ---- sequences (CO-022) ----------------------------------------------------------------------------------------------------------------------

    /** The period-end check of an allocation sequence: for each cycle in order, whether it ran in the period, and whether it ran before its predecessor. */
    public Map<String, Object> checkSequence(String sequenceCode, String company, String period) {
        bounds(period);
        Doc seq = store().find("ref." + CoA1.ALLOC_SEQUENCE, sequenceCode == null ? "" : sequenceCode.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("Allocation sequence " + sequenceCode + " does not exist or is inactive."));
        Map<String, Doc> executed = new LinkedHashMap<>();
        for (Doc r : store().list(RecordStore.Query.of(CoDocTypes.RUN).company(company).status("EXECUTED").limit(5000)))
            if (period.equals(Data.str(r.data(), "period"))) executed.putIfAbsent(Data.str(r.data(), "cycle"), r);
        List<Map<String, Object>> steps = new ArrayList<>();
        java.time.Instant prev = null; boolean ok = true; int n = 0;
        for (String c : Data.str(seq.data(), "cycles").split(",")) {
            String cyc = c.trim();
            if (cyc.isEmpty()) continue;
            n++;
            Doc run = executed.get(cyc);
            String status = run == null ? "NOT_RUN" : (prev != null && run.updatedAt().isBefore(prev)) ? "OUT_OF_ORDER" : "DONE";
            if (!"DONE".equals(status)) ok = false;
            if (run != null) prev = run.updatedAt();
            steps.add(Data.mapOf("step", (long) n, "cycle", cyc, "status", status, "run", run == null ? null : run.number()));
        }
        return Data.mapOf("sequence", seq.number(), "companyCode", company, "period", period, "steps", steps, "complete", ok);
    }
}
