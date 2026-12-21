package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.co.api.CoSettlementApi;
import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Settlement of project cost (PS-034, CO-046): the cost booked on the WBS elements of a project and not yet settled is moved, by the settlement rules (receivers and shares), to cost centres, internal orders,
 * profitability segments, general ledger accounts (event PS_SETTLEMENT_GL) or assets under construction (through the Fixed Assets port). The project cost centre is credited, so the project's own balance clears.
 * A settlement is a document: calculated as a draft, posted, reversible. Behind ps.settlement.enabled (off by default). The ledger and asset receivers have their own switches and fail closed.
 */
@Service
public class PsSettlementService implements UnsettledCost {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostingApi costing;
    private final CoSettlementApi receivers;
    private final PostingApi posting;
    private final List<AssetCapitalisation> capitalisers;
    private final Clock clock;

    public PsSettlementService(RecordStores stores, ConfigApi config, CostingApi costing, CoSettlementApi receivers, PostingApi posting, List<AssetCapitalisation> capitalisers, Clock clock) {
        this.stores = stores; this.config = config; this.costing = costing; this.receivers = receivers; this.posting = posting; this.capitalisers = capitalisers; this.clock = clock;
    }

    private RecordStore store() { return stores.of("ps"); }

    public boolean enabled(String company) { return config.bool(PsW3.CFG_SETTLEMENT, company); }

    private void requireEnabled(String company) {
        if (!enabled(company)) throw new PlatformException.Conflict("Project settlement is switched off (configuration " + PsW3.CFG_SETTLEMENT + ").");
    }

    private Doc project(String number) { return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.Invalid("Project " + number + " does not exist.")); }

    private static Map<String, Map<String, Object>> byWbs(Doc prj) { Map<String, Map<String, Object>> m = new LinkedHashMap<>(); for (Map<String, Object> l : Data.lines(prj.data())) m.put(Data.str(l, "wbs"), l); return m; }

    /** The WBS element and everything below it. */
    static List<String> scope(Doc prj, String wbs) {
        List<String> out = new ArrayList<>();
        Map<String, Map<String, Object>> el = byWbs(prj);
        for (String w : el.keySet()) {
            if (wbs == null) { out.add(w); continue; }
            String p = w; int guard = 0;
            while (p != null && guard++ < 60) { if (p.equals(wbs)) { out.add(w); break; } p = Data.str(el.get(p), "parent"); }
        }
        return out;
    }

    // ---- position -------------------------------------------------------------------------------------------------------------------------

    /** Booked, settled and unsettled cost per WBS element up to a date; only elements that carry cost or settlement. Cost elements of the profile range only. */
    Map<String, long[]> position(Doc prj, LocalDate upTo, String elementFrom, String elementTo) {
        Map<String, long[]> out = new TreeMap<>(Comparator.comparing(PsSettlementService::sortKey));
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()).status("POSTED").limit(500_000))) {
            if (c.docDate() != null && upTo != null && c.docDate().isAfter(upTo)) continue;
            String el = Data.str(c.data(), "costElement");
            if ((elementFrom != null && el != null && el.compareTo(elementFrom) < 0) || (elementTo != null && el != null && el.compareTo(elementTo) > 0)) continue;
            out.computeIfAbsent(Data.str(c.data(), "wbs"), k -> new long[2])[0] += c.amount();
        }
        for (Doc s : store().list(RecordStore.Query.of(PsW3.SETTLEMENT).data("project", prj.number()).status("POSTED").limit(50_000)))
            if (s.data().get("wbsAmounts") instanceof Map<?, ?> m) for (var e : m.entrySet()) out.computeIfAbsent(String.valueOf(e.getKey()), k -> new long[2])[1] += Data.dec(e.getValue()).longValue();
        return out;
    }

    private static String sortKey(String wbs) {
        StringBuilder sb = new StringBuilder();
        for (String p : wbs.split("\\.")) sb.append(p.matches("\\d+") ? String.format("%08d", Long.parseLong(p)) : p).append('.');
        return sb.toString();
    }

    private Doc profile(String code) {
        if (code == null) return null;
        Doc p = store().find("ref." + PsW3.SETTLEMENT_PROFILE, code.trim().toUpperCase()).orElseThrow(() -> new PlatformException.Invalid("Settlement profile " + code + " does not exist."));
        if (!"ACTIVE".equals(p.status())) throw new PlatformException.Invalid("Settlement profile " + code + " is switched off.");
        return p;
    }

    /** The active rules of a project valid on a date, with the profile restriction applied. */
    private List<Doc> rules(String project, LocalDate on, String profile) {
        List<Doc> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of("ref." + PsW3.SETTLEMENT_RULE).status("ACTIVE").data("project", project).limit(5000))) {
            String from = Data.str(r.data(), "validFrom"), to = Data.str(r.data(), "validTo"), rp = Data.str(r.data(), "profile");
            if (from != null && on.isBefore(LocalDate.parse(from))) continue;
            if (to != null && on.isAfter(LocalDate.parse(to))) continue;
            if (profile != null && rp != null && !rp.equals(profile)) continue;
            if (profile == null && rp != null) continue;
            out.add(r);
        }
        out.sort(Comparator.comparing(Doc::number));
        return out;
    }

    /** The rules that apply to one WBS element: its own, else those of the nearest ancestor, else the project-wide ones. */
    private List<Doc> rulesFor(Doc prj, String wbs, List<Doc> all) {
        Map<String, Map<String, Object>> el = byWbs(prj);
        String w = wbs; int guard = 0;
        while (w != null && guard++ < 60) {
            final String x = w;
            List<Doc> own = all.stream().filter(r -> x.equals(Data.str(r.data(), "wbs"))).toList();
            if (!own.isEmpty()) return own;
            w = Data.str(el.get(w), "parent");
        }
        return all.stream().filter(r -> Data.str(r.data(), "wbs") == null).toList();
    }

    private List<String> receiverProblems(Doc rule, Doc prj, Doc profile) {
        List<String> e = new ArrayList<>();
        String type = Data.str(rule.data(), "receiverType"), rcv = Data.str(rule.data(), "receiver");
        if (profile != null && !Arrays.stream(Data.str(profile.data(), "receiverTypes").split(",")).map(String::trim).toList().contains(type)) e.add("Settlement profile " + profile.number() + " does not allow receiver type " + type + " (rule " + rule.number() + ").");
        switch (type) {
            case "GL" -> { if (!config.bool(PsW3.CFG_SETTLE_GL, prj.companyCode())) e.add("Rule " + rule.number() + " settles to the ledger, which is switched off (" + PsW3.CFG_SETTLE_GL + ")."); }
            case "ASSET" -> {
                if (!config.bool(PsW3.CFG_SETTLE_ASSET, prj.companyCode())) e.add("Rule " + rule.number() + " capitalises to an asset, which is switched off (" + PsW3.CFG_SETTLE_ASSET + ").");
                else if (capitalisers.stream().noneMatch(c -> c.availableFor(prj.companyCode()))) e.add("Rule " + rule.number() + " capitalises to an asset, which needs the Fixed Assets settlement (not available yet).");
            }
            default -> e.addAll(receivers.check(type, rcv, prj.companyCode(), chars(Data.str(rule.data(), "characteristics")), Data.str(rule.data(), "valueField")).stream().map(x -> x + " (rule " + rule.number() + ")").toList());
        }
        return e;
    }

    static Map<String, String> chars(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text != null) for (String p : text.split(";")) { int i = p.indexOf('='); if (i > 0) out.put(p.substring(0, i).trim().toUpperCase(), p.substring(i + 1).trim()); }
        return out;
    }

    private record Calc(List<Map<String, Object>> lines, Map<String, Long> wbsAmounts, List<String> errors, List<String> skipped) {}

    private Calc calculate(Doc prj, LocalDate date, String wbs, Doc profile, boolean partial) {
        String from = profile == null ? null : Data.str(profile.data(), "elementFrom"), to = profile == null ? null : Data.str(profile.data(), "elementTo");
        Map<String, long[]> pos = position(prj, date, from, to);
        List<String> inScope = scope(prj, wbs);
        List<Doc> all = rules(prj.number(), date, profile == null ? null : profile.number());
        Map<String, Map<String, Object>> el = byWbs(prj);
        List<Map<String, Object>> lines = new ArrayList<>();
        Map<String, Long> wa = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>(), skipped = new ArrayList<>();
        for (var e : pos.entrySet()) {
            String w = e.getKey();
            long unsettled = e.getValue()[0] - e.getValue()[1];
            if (unsettled == 0 || !inScope.contains(w)) continue;
            if (!el.containsKey(w)) { errors.add("WBS element " + w + " carries cost but is not in project " + prj.number() + "."); continue; }
            List<Doc> rs = rulesFor(prj, w, all);
            if (rs.isEmpty()) {
                if (partial || (profile != null && "YES".equals(Data.str(profile.data(), "allowPartial")))) { skipped.add(w + " (" + unsettled + ")"); continue; }
                errors.add("WBS element " + w + " has unsettled cost " + unsettled + " (minor units) and no settlement rule.");
                continue;
            }
            long bp = rs.stream().mapToLong(r -> Data.lng(r.data(), "shareBp")).sum();
            if (bp != 10_000) { errors.add("The settlement rules of WBS element " + w + " total " + bp + " basis points; they must total 10000."); continue; }
            long given = 0;
            for (int i = 0; i < rs.size(); i++) {
                Doc r = rs.get(i);
                long share = i == rs.size() - 1 ? unsettled - given : BigDecimal.valueOf(unsettled).multiply(BigDecimal.valueOf(Data.lng(r.data(), "shareBp"))).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
                given += share;
                if (share == 0) continue;
                String type = Data.str(r.data(), "receiverType");
                if (share < 0 && ("GL".equals(type) || "ASSET".equals(type))) { errors.add("WBS element " + w + " has a net credit to settle; a " + type + " receiver cannot take a credit (rule " + r.number() + ")."); continue; }
                errors.addAll(receiverProblems(r, prj, profile));
                lines.add(new LinkedHashMap<>(Data.mapOf("wbs", w, "receiverType", type, "receiver", Data.str(r.data(), "receiver"), "amount", share, "rule", r.number())));
            }
            wa.put(w, unsettled);
        }
        return new Calc(lines, wa, errors.stream().distinct().toList(), skipped);
    }

    // ---- document ---------------------------------------------------------------------------------------------------------------------------

    public Doc beforeSave(Doc d, boolean creating) {
        requireEnabled(d.companyCode());
        Doc prj = project(Data.str(d.data(), "project"));
        List<String> errors = new ArrayList<>();
        if (!prj.companyCode().equals(d.companyCode())) errors.add("Project " + prj.number() + " belongs to company code " + prj.companyCode() + ".");
        if (!List.of("ACTIVE", "CLOSED").contains(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + "; only an active or closed project is settled.");
        String wbs = Data.str(d.data(), "wbs");
        if (wbs != null && !byWbs(prj).containsKey(wbs)) errors.add("WBS element " + wbs + " is not in project " + prj.number() + ".");
        LocalDate date = null;
        try { date = LocalDate.parse(Data.str(d.data(), "postingDate")); } catch (DateTimeParseException | NullPointerException e) { errors.add("The settlement date looks like 2026-11-30."); }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc profile = profile(Data.str(d.data(), "profile"));
        Calc c = calculate(prj, date, wbs, profile, "YES".equals(Data.str(d.data(), "partial")));
        if (!c.errors().isEmpty()) throw new PlatformException.Invalid(c.errors());
        if (c.lines().isEmpty()) throw new PlatformException.Invalid("Nothing to settle: project " + prj.number() + (wbs == null ? "" : ", WBS element " + wbs + " and below,") + " has no unsettled cost up to " + date + "." + (c.skipped().isEmpty() ? "" : " Left without a rule: " + String.join(", ", c.skipped()) + "."));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", c.lines()); m.put("wbsAmounts", new LinkedHashMap<>(c.wbsAmounts())); m.put("skipped", c.skipped());
        long total = c.wbsAmounts().values().stream().mapToLong(Long::longValue).sum();
        return d.withData(m).withCurrency(prj.currency()).withAmount(total);
    }

    private String element() { String e = config.string(PsW3.CFG_SETTLE_ELEMENT, null); return e == null || e.isBlank() ? "SETTLEMENT_SENT" : e.trim(); }

    /** A reversal must work even when the capitalisation switches were turned off after the posting: any registered implementation will do. */
    private AssetCapitalisation capitaliserForReversal() {
        return capitalisers.stream().filter(AssetCapitalisation::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("Reversal of a capitalisation to an asset needs the Fixed Assets settlement (not available yet); nothing was reversed."));
    }

    private AssetCapitalisation capitaliser(String companyCode) {
        return capitalisers.stream().filter(c -> c.availableFor(companyCode)).findFirst().orElseThrow(() -> new PlatformException.Conflict("Capitalisation to an asset needs the Fixed Assets settlement (not available yet); nothing was posted."));
    }

    @SuppressWarnings("unchecked")
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        requireEnabled(d.companyCode());
        Doc prj = project(Data.str(d.data(), "project"));
        LocalDate date = LocalDate.parse(Data.str(d.data(), "postingDate"));
        if ("reverse".equals(action)) {
            LocalDate on = LocalDate.now(clock);
            receivers.reverseBySource(d.companyCode(), d.number(), on, by.username());
            List<Map<String, Object>> lines = Data.lines(d.data());
            for (Map<String, Object> l : lines) {
                if (Data.str(l, "ledgerDocument") == null) continue;
                if ("ASSET".equals(Data.str(l, "receiverType"))) capitaliserForReversal().reverse(d.companyCode(), "ps", PsW3.SETTLEMENT, d.number() + "-" + Data.lng(l, "no"), on, Data.str(params, "reason"), by.username());
                else posting.reverse(new ReversalRequest(d.companyCode(), Data.str(l, "ledgerDocument"), on, "Reversal of settlement " + d.number() + ": " + Data.str(params, "reason"), "ps", by.username()));
            }
            return d.put("reversalReason", Data.str(params, "reason")).put("reversedBy", by.username()).put("reversedOn", on.toString());
        }
        // post: recompute and compare with the draft, so a booking or settlement since the draft was saved is never settled blind
        Doc profile = profile(Data.str(d.data(), "profile"));
        Calc c = calculate(prj, date, Data.str(d.data(), "wbs"), profile, "YES".equals(Data.str(d.data(), "partial")));
        if (!c.errors().isEmpty()) throw new PlatformException.Invalid(c.errors());
        List<Map<String, Object>> stored = Data.lines(d.data());
        boolean same = stored.size() == c.lines().size();
        for (int i = 0; same && i < stored.size(); i++) same = Data.str(stored.get(i), "wbs").equals(c.lines().get(i).get("wbs")) && Data.str(stored.get(i), "rule").equals(c.lines().get(i).get("rule")) && Data.lng(stored.get(i), "amount") == (Long) c.lines().get(i).get("amount");
        if (!same) throw new PlatformException.Invalid("Cost was booked or settled since this draft was calculated; open the draft and save it again before posting.");
        String cc = Data.str(prj.data(), "costCentre");
        List<String> ledgerProblems = new ArrayList<>();   // simulate every ledger receiver first: a refusal then leaves Controlling untouched even where no transaction would roll it back
        int probe = 0;
        for (Map<String, Object> l : stored) {
            probe++;
            if (!"GL".equals(Data.str(l, "receiverType"))) continue;
            PostingPreview pv = posting.simulate(glRequest(d, prj, l, probe, date, by));
            if (!pv.ok()) ledgerProblems.addAll(pv.errors());
        }
        if (!ledgerProblems.isEmpty()) throw new PlatformException.Invalid(ledgerProblems.stream().distinct().toList());
        for (var e : c.wbsAmounts().entrySet())
            costing.record(new CostingApi.Actual(cc, d.companyCode(), date, element(), -e.getValue(), prj.currency(), d.number(), "Settlement of project " + prj.number() + " WBS " + e.getKey()), by.username());
        int no = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : stored) {
            no++;
            l.put("no", (long) no);
            String type = Data.str(l, "receiverType"), rcv = Data.str(l, "receiver");
            long amount = Data.lng(l, "amount");
            Doc rule = store().find("ref." + PsW3.SETTLEMENT_RULE, Data.str(l, "rule")).orElseThrow();
            String wbs = Data.str(l, "wbs");
            LineDimensions dims = LineDimensions.of(null, null, null, prj.number(), LineDimensions.qualifiedWbs(prj.number(), wbs));
            switch (type) {
                case "GL" -> {
                    PostingResult r = posting.post(glRequest(d, prj, l, no, date, by));
                    l.put("ledgerDocument", r.documentNumber());
                }
                case "ASSET" -> {
                    AssetCapitalisation.Result r = capitaliser(d.companyCode()).capitalise(new AssetCapitalisation.Request(d.companyCode(), rcv, amount, prj.currency(), date, "ps", PsW3.SETTLEMENT, d.number() + "-" + no, "Settlement " + d.number() + " of project " + prj.number(), dims, by.username()));
                    l.put("ledgerDocument", r.documentNumber());
                }
                default -> receivers.receive(new CoSettlementApi.Receipt(type, rcv, d.companyCode(), date, amount, prj.currency(), d.number(), "Settled from project " + prj.number() + " WBS " + wbs, chars(Data.str(rule.data(), "characteristics")), Data.str(rule.data(), "valueField"), prj.number(), wbs), by.username());
            }
            out.add(l);
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("postedBy", by.username()); m.put("postedOn", LocalDate.now(clock).toString());
        return d.withData(m);
    }

    private static PostingRequest glRequest(Doc d, Doc prj, Map<String, Object> l, int no, LocalDate date, Principal by) {
        String wbs = Data.str(l, "wbs");
        return new PostingRequest("PS_SETTLEMENT_GL", d.companyCode(), date, prj.currency(), "ps", PsW3.SETTLEMENT, d.number() + "-" + no, null, "Settlement " + d.number() + " of project " + prj.number() + " WBS " + wbs, d.number(),
                Map.of("materialGroup", Data.str(l, "receiver")), List.of(new PostingRequest.Item("VALUE", Data.lng(l, "amount"))), List.of(), by.username())
                .withLedgerDimensions(LineDimensions.of(null, null, null, prj.number(), LineDimensions.qualifiedWbs(prj.number(), wbs)));
    }

    // ---- reads --------------------------------------------------------------------------------------------------------------------------------

    /** Cost still unsettled on the project (all elements), used by the close check. */
    @Override public long unsettled(Doc prj, LocalDate upTo) {
        long sum = 0;
        for (long[] v : position(prj, upTo, null, null).values()) sum += v[0] - v[1];
        return sum;
    }

    /** Booked, settled and unsettled cost per WBS element with the rules that would settle it. */
    public Map<String, Object> preview(String project, LocalDate asOf, String profileCode) {
        Doc prj = project(project);
        LocalDate on = asOf == null ? LocalDate.now(clock) : asOf;
        Doc profile = profile(profileCode);
        Map<String, long[]> pos = position(prj, on, profile == null ? null : Data.str(profile.data(), "elementFrom"), profile == null ? null : Data.str(profile.data(), "elementTo"));
        List<Doc> all = rules(prj.number(), on, profile == null ? null : profile.number());
        List<Map<String, Object>> rows = new ArrayList<>();
        long b = 0, s = 0;
        for (var e : pos.entrySet()) {
            List<Doc> rs = rulesFor(prj, e.getKey(), all);
            long share = rs.stream().mapToLong(r -> Data.lng(r.data(), "shareBp")).sum();
            long un = e.getValue()[0] - e.getValue()[1];
            String status = un == 0 ? "SETTLED" : rs.isEmpty() ? "NO_RULE" : share != 10_000 ? "RULES_DO_NOT_TOTAL_10000" : "READY";
            rows.add(Data.mapOf("wbs", e.getKey(), "booked", e.getValue()[0], "settled", e.getValue()[1], "unsettled", un, "rules", (long) rs.size(), "shareBp", share, "receivers", String.join(", ", rs.stream().map(r -> Data.str(r.data(), "receiverType") + " " + Data.str(r.data(), "receiver") + " " + Data.lng(r.data(), "shareBp") + " bp").toList()), "status", status));
            b += e.getValue()[0]; s += e.getValue()[1];
        }
        List<Map<String, Object>> history = new ArrayList<>();
        for (Doc h : store().list(RecordStore.Query.of(PsW3.SETTLEMENT).data("project", prj.number()).limit(1000))) history.add(Data.mapOf("settlement", h.number(), "status", h.status(), "date", Data.str(h.data(), "postingDate"), "amount", h.amount()));
        return Data.mapOf("project", prj.number(), "asOf", on.toString(), "currency", prj.currency(), "rows", rows, "booked", b, "settled", s, "unsettled", b - s, "settlements", history, "enabled", enabled(prj.companyCode()),
                "note", "Booked is the posted project cost bookings up to the date (cost elements of the profile only); settled is what posted settlements moved out. A WBS element needs rules that total 10000 basis points.");
    }

    /** Hook helper: settlement documents of a project that are not reversed. */
    public int postedCount(String project) { return store().list(RecordStore.Query.of(PsW3.SETTLEMENT).data("project", project).status("POSTED").limit(10_000)).size(); }

}
