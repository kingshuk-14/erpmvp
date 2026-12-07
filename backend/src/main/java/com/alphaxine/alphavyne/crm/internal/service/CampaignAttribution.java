package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Multi-touch attribution and channel / programme roll-up of campaigns (CRM-005). A touch records that a campaign reached a customer account or a lead on a date. A won
 * opportunity is credited to the touches of its customer or originating lead dated on or before the day it was won: FIRST gives the whole value to the earliest touch,
 * LAST to the latest, LINEAR splits it equally (the remainder of the division goes to the earliest touches, so the credits add up to the exact value). Opportunities
 * without any touch are reported as unattributed. A campaign may name a parent campaign; the programme view adds up a campaign and everything below it. Amounts of
 * different currencies are never added.
 */
@Service
public class CampaignAttribution {
    public static final String[] MODELS = CrmDocTypes.ATTRIBUTION_MODELS;
    private final DocEngine engine;

    public CampaignAttribution(DocEngine engine) { this.engine = engine; }

    private static String model(String m) {
        String x = m == null || m.isBlank() ? "LINEAR" : m.trim().toUpperCase();
        if (!List.of(MODELS).contains(x)) throw new PlatformException.Invalid("Unknown attribution model " + m + "; use FIRST, LAST or LINEAR.");
        return x;
    }

    private record Credit(long value, long opportunities) {}

    /** Per campaign and currency: attributed won value and the number of won opportunities that credited it; plus the unattributed remainder per currency. */
    private Map<String, Object> credits(String model, Principal by, Map<String, Map<String, long[]>> perCampaign, Map<String, long[]> unattributed) {
        List<Doc> touches = engine.list("crm", CrmDocTypes.TOUCH, RecordStore.Query.of(CrmDocTypes.TOUCH).limit(100_000), by);
        touches.sort(Comparator.comparing((Doc t) -> Data.str(t.data(), "touchDate")).thenComparing(Doc::number));
        long attributed = 0;
        for (Doc o : engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).status("WON").limit(100_000), by)) {
            String closed = Data.str(o.data(), "closedAt");
            LocalDate closedOn = closed == null ? LocalDate.MAX : LocalDate.parse(closed.substring(0, 10));
            String cust = o.partnerId(), lead = Data.str(o.data(), "lead"), cur = Data.str(o.data(), "currency") == null ? "?" : Data.str(o.data(), "currency");
            List<Doc> mine = new ArrayList<>();
            for (Doc t : touches) {
                boolean same = (cust != null && cust.equals(Data.str(t.data(), "customer"))) || (lead != null && lead.equals(Data.str(t.data(), "lead")));
                if (same && !LocalDate.parse(Data.str(t.data(), "touchDate")).isAfter(closedOn)) mine.add(t);
            }
            if (mine.isEmpty()) { long[] u = unattributed.computeIfAbsent(cur, k -> new long[2]); u[0] += o.amount(); u[1]++; continue; }
            List<Doc> credited = "FIRST".equals(model) ? List.of(mine.get(0)) : "LAST".equals(model) ? List.of(mine.get(mine.size() - 1)) : mine;
            long k = credited.size(), base = o.amount() / k, rem = o.amount() % k;
            for (int i = 0; i < k; i++) {
                String camp = Data.str(credited.get(i).data(), "campaign");
                long[] v = perCampaign.computeIfAbsent(camp, c -> new java.util.HashMap<String, long[]>()).computeIfAbsent(cur, c -> new long[2]);
                v[0] += base + (i < rem ? 1 : 0); v[1]++;
                attributed += base + (i < rem ? 1 : 0);
            }
        }
        return Data.mapOf("attributedTotal", attributed);
    }

    private Set<String> withDescendants(String root, Principal by) {
        Map<String, List<String>> kids = new LinkedHashMap<>();
        for (Doc c : engine.list("crm", CrmDocTypes.CAMPAIGN, RecordStore.Query.of(CrmDocTypes.CAMPAIGN).limit(100_000), by)) {
            String p = Data.str(c.data(), "parentCampaign");
            if (p != null) kids.computeIfAbsent(p, k -> new ArrayList<>()).add(c.number());
        }
        Set<String> out = new LinkedHashSet<>();
        List<String> todo = new ArrayList<>(List.of(root));
        while (!todo.isEmpty()) { String c = todo.remove(0); if (out.add(c)) todo.addAll(kids.getOrDefault(c, List.of())); }
        return out;
    }

    /** One campaign and its sub-campaigns: touches, budget, attributed won value per currency under the chosen model, return on budget, and the part of the pipeline nobody touched. */
    public Map<String, Object> campaign(String campaign, String model, Principal by) {
        String m = model(model);
        Doc root = engine.get("crm", CrmDocTypes.CAMPAIGN, campaign, by);
        Set<String> set = withDescendants(campaign, by);
        Map<String, Map<String, long[]>> per = new LinkedHashMap<>();
        Map<String, long[]> unattributed = new LinkedHashMap<>();
        credits(m, by, per, unattributed);
        long budgetSum = 0, touches = 0;
        for (String c : set) { Doc d = engine.get("crm", CrmDocTypes.CAMPAIGN, c, by); budgetSum += d.data().get("budget") == null ? 0 : Data.lng(d.data(), "budget"); }
        final long budget = budgetSum;
        for (Doc t : engine.list("crm", CrmDocTypes.TOUCH, RecordStore.Query.of(CrmDocTypes.TOUCH).limit(100_000), by)) if (set.contains(Data.str(t.data(), "campaign"))) touches++;
        Map<String, long[]> byCur = new TreeMap<>();
        for (String c : set) for (var e : per.getOrDefault(c, Map.of()).entrySet()) { long[] v = byCur.computeIfAbsent(e.getKey(), k -> new long[2]); v[0] += e.getValue()[0]; v[1] += e.getValue()[1]; }
        List<Object> rows = new ArrayList<>();
        byCur.forEach((cur, v) -> rows.add(Data.mapOf("currency", cur, "attributedWonValue", v[0], "creditedOpportunities", v[1], "returnBp", budget == 0 ? null : (v[0] - budget) * 10_000 / budget)));
        List<Object> un = new ArrayList<>();
        unattributed.forEach((cur, v) -> un.add(Data.mapOf("currency", cur, "wonValue", v[0], "opportunities", v[1])));
        return Data.mapOf("campaign", campaign, "name", Data.str(root.data(), "name"), "model", m, "campaigns", new ArrayList<>(set), "touches", touches, "budget", budget, "attribution", rows, "unattributedWon", un,
                "note", "Budget is added across the programme in the campaigns' own amounts (no currency); returnBp compares it with the attributed won value of the same number. FIRST, LAST and LINEAR over touches dated on or before the win.");
    }

    /** Response by channel (the channel text of each campaign): campaigns, touches, budget and attributed won value. */
    public Map<String, Object> channels(String model, Principal by) {
        String m = model(model);
        Map<String, Map<String, long[]>> per = new LinkedHashMap<>();
        credits(m, by, per, new LinkedHashMap<>());
        Map<String, Doc> campaigns = new LinkedHashMap<>();
        for (Doc c : engine.list("crm", CrmDocTypes.CAMPAIGN, RecordStore.Query.of(CrmDocTypes.CAMPAIGN).limit(100_000), by)) campaigns.put(c.number(), c);
        Map<String, long[]> touchesBy = new TreeMap<>();   // channel -> touches, campaigns, budget
        Map<String, Map<String, long[]>> valueBy = new TreeMap<>();
        for (Doc c : campaigns.values()) {
            String ch = Data.str(c.data(), "channel") == null ? "(none)" : Data.str(c.data(), "channel");
            long[] t = touchesBy.computeIfAbsent(ch, k -> new long[3]);
            t[1]++; t[2] += c.data().get("budget") == null ? 0 : Data.lng(c.data(), "budget");
            for (var e : per.getOrDefault(c.number(), Map.of()).entrySet()) valueBy.computeIfAbsent(ch, k -> new TreeMap<>()).computeIfAbsent(e.getKey(), k -> new long[2])[0] += e.getValue()[0];
        }
        for (Doc t : engine.list("crm", CrmDocTypes.TOUCH, RecordStore.Query.of(CrmDocTypes.TOUCH).limit(100_000), by)) {
            Doc c = campaigns.get(Data.str(t.data(), "campaign"));
            if (c != null) touchesBy.get(Data.str(c.data(), "channel") == null ? "(none)" : Data.str(c.data(), "channel"))[0]++;
        }
        List<Object> rows = new ArrayList<>();
        touchesBy.forEach((ch, t) -> {
            List<Object> vals = new ArrayList<>();
            valueBy.getOrDefault(ch, Map.of()).forEach((cur, v) -> vals.add(Data.mapOf("currency", cur, "attributedWonValue", v[0])));
            rows.add(Data.mapOf("channel", ch, "campaigns", t[1], "touches", t[0], "budget", t[2], "attribution", vals));
        });
        return Data.mapOf("model", m, "channels", rows);
    }
}
