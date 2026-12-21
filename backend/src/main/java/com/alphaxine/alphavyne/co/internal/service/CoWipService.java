package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoWip;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** CO-036: WIP of internal orders at a period end, recorded per run and, behind its own switch, posted to the ledger as the change since the previous run. Fails closed on every unmapped event before anything is posted. */
@Service
public class CoWipService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final Clock clock;

    public CoWipService(RecordStores stores, ConfigApi config, PostingApi posting, OrgDirectory org, Clock clock) { this.stores = stores; this.config = config; this.posting = posting; this.org = org; this.clock = clock; }

    private RecordStore store() { return stores.of("co"); }

    private List<String> types(String company) {
        String v = config.string(CoWip.CFG_ORDER_TYPES, company);
        return v == null || v.isBlank() ? List.of() : Arrays.stream(v.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private Doc previous(String company, LocalDate before) {
        Doc best = null;
        for (Doc r : store().list(RecordStore.Query.of(CoWip.RUN).company(company).status("POSTED").limit(10_000))) if (r.docDate().isBefore(before) && (best == null || r.docDate().isAfter(best.docDate()))) best = r;
        return best;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> calculate(String company, LocalDate at) {
        List<String> types = types(company);
        Doc prev = previous(company, at);
        Map<String, Long> before = new LinkedHashMap<>(), ledgerBefore = new LinkedHashMap<>();
        if (prev != null && prev.data().get("wipLines") instanceof List<?> l) for (Object o : l) { Map<String, Object> m = (Map<String, Object>) o; before.put(Data.str(m, "order"), Data.lng(m, "wip")); ledgerBefore.put(Data.str(m, "order"), Data.lng(m, "ledgerAfter")); }
        List<Object> lines = new ArrayList<>();
        long total = 0, delta = 0;
        java.util.Set<String> seen = new java.util.TreeSet<>();
        for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.INTORDER).company(company).limit(50_000))) {
            if (!types.contains(Data.str(o.data(), "orderType"))) continue;
            long wip = 0;
            boolean open = List.of("RELEASED", "TECO").contains(o.status());
            if (open) for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).status("POSTED").data("internalOrder", o.number()).limit(100_000))) if (!a.docDate().isAfter(at)) wip += a.amount();
            long was = before.getOrDefault(o.number(), 0L);
            long inLedger = ledgerBefore.getOrDefault(o.number(), 0L);
            if (wip == 0 && was == 0 && inLedger == 0) continue;
            seen.add(o.number());
            lines.add(new LinkedHashMap<>(Data.mapOf("order", o.number(), "costCentre", Data.str(o.data(), "costCentre"), "wip", wip, "previous", was, "change", wip - was, "ledgerBefore", inLedger, "ledgerChange", wip - inLedger)));
            total += wip; delta += wip - was;
        }
        for (Map.Entry<String, Long> e : before.entrySet()) if (!seen.contains(e.getKey()) && (e.getValue() != 0 || ledgerBefore.getOrDefault(e.getKey(), 0L) != 0)) {   // an order no longer in scope releases what it carried
            Doc o = store().find(CoDocTypes.INTORDER, e.getKey()).orElse(null);
            long inLedger = ledgerBefore.getOrDefault(e.getKey(), 0L);
            lines.add(new LinkedHashMap<>(Data.mapOf("order", e.getKey(), "costCentre", o == null ? "" : Data.str(o.data(), "costCentre"), "wip", 0L, "previous", e.getValue(), "change", -e.getValue(), "ledgerBefore", inLedger, "ledgerChange", -inLedger)));
            delta -= e.getValue();
        }
        return Data.mapOf("company", company, "asOf", at.toString(), "orderTypes", String.join(",", types), "previousRun", prev == null ? null : prev.number(), "lines", lines, "totalWip", total, "change", delta, "enabled", config.bool(CoWip.CFG_ENABLED, company), "ledger", config.bool(CoWip.CFG_LEDGER, company));
    }

    public Doc beforeSave(Doc d, boolean creating) {
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(false)) throw new PlatformException.Invalid("The currency must be the currency of company code " + d.companyCode() + ".");
        return d;
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    private PostingRequest request(Doc run, Map<String, Object> l, long change, String actor) {
        String event = change > 0 ? "CO_WIP_BUILD" : "CO_WIP_RELEASE";
        return new PostingRequest(event, run.companyCode(), run.docDate(), run.currency(), "co", "CO_WIP_RUN", run.number() + "-" + Data.str(l, "order"), null, "WIP of order " + Data.str(l, "order") + " at " + run.docDate(), run.number(),
                Map.of(), List.of(new PostingRequest.Item("VALUE", Math.abs(change))), List.of(), actor).withLedgerDimensions(LineDimensions.of(Data.str(l, "costCentre"), null, null, null, null));
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        String company = d.companyCode();
        if (!config.bool(CoWip.CFG_ENABLED, company)) throw new PlatformException.Conflict("WIP calculation is switched off (" + CoWip.CFG_ENABLED + ").");
        if (types(company).isEmpty()) throw new PlatformException.Conflict("No order type carries work in progress: set " + CoWip.CFG_ORDER_TYPES + " (for example CAMPAIGN,RD); nothing was recorded.");
        for (Doc r : store().list(RecordStore.Query.of(CoWip.RUN).company(company).status("POSTED").limit(10_000)))
            if (!r.docDate().isBefore(d.docDate())) throw new PlatformException.Invalid("Run " + r.number() + " already covers " + r.docDate() + "; a WIP run must be after the latest posted run (reverse it first).");
        boolean ledger = "YES".equals(Data.str(d.data(), "toLedger"));
        if (ledger && !config.bool(CoWip.CFG_LEDGER, company)) throw new PlatformException.Conflict("Posting WIP to the ledger is switched off (" + CoWip.CFG_LEDGER + ").");
        Map<String, Object> calc = calculate(company, d.docDate());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) (List<?>) calc.get("lines");
        if (lines.isEmpty()) throw new PlatformException.Invalid("No order carries work in progress at " + d.docDate() + ".");
        List<PostingRequest> reqs = new ArrayList<>();
        if (ledger) {
            List<String> problems = new ArrayList<>();
            for (Map<String, Object> l : lines) if (Data.lng(l, "ledgerChange") != 0) { PostingRequest r = request(d, l, Data.lng(l, "ledgerChange"), by.username()); reqs.add(r); var pv = posting.simulate(r); if (!pv.ok()) problems.addAll(pv.errors()); }
            if (!problems.isEmpty()) throw new PlatformException.Invalid(problems.stream().distinct().toList());
        }
        for (Map<String, Object> l : lines) l.put("ledgerAfter", ledger ? Data.lng(l, "wip") : Data.lng(l, "ledgerBefore"));
        List<Object> docs = new ArrayList<>();
        for (PostingRequest r : reqs) docs.add(Data.mapOf("key", r.sourceId(), "document", posting.post(r).documentNumber()));
        return d.put("wipLines", new ArrayList<Object>(lines)).put("totalWip", Data.lng(calc, "totalWip")).put("ledgerDocuments", docs).put("previousRun", calc.get("previousRun"));
    }

    @SuppressWarnings("unchecked")
    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        for (Doc r : store().list(RecordStore.Query.of(CoWip.RUN).company(d.companyCode()).status("POSTED").limit(10_000)))
            if (r.docDate().isAfter(d.docDate())) throw new PlatformException.Invalid("Run " + r.number() + " follows this one; reverse the latest run first.");
        String reason = Data.str(params, "reason");
        if (d.data().get("ledgerDocuments") instanceof List<?> l) for (Object o : l) {
            posting.reverse(new ReversalRequest(d.companyCode(), Data.str((Map<String, Object>) o, "document"), LocalDate.now(clock), "Reversal of WIP run " + d.number() + ": " + reason, "co", by.username()));
        }
        return d.put("reversalReason", reason);
    }
}
