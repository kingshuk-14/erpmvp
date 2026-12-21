package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Forecast by category and quota attainment. An open opportunity is COMMIT, BEST_CASE or PIPELINE: the category set on the opportunity wins (OMITTED leaves it
 * out), otherwise it follows the stage win probability against two configurable thresholds. The owner of an opportunity is the user who created it. Won value
 * counts in the month the opportunity was won; open value in its expected close month. A quota (Admin Console, Sales quotas) is a target per owner and month;
 * attainment is won value against it and the projection adds the commit category. Amounts of different currencies are never added.
 */
@Service("crmForecastService")   // explicit: mm.internal.service.ForecastService has the same simple name (default bean names would collide at start-up)
public class ForecastService {
    public static final String[] CATEGORIES = {"PIPELINE", "BEST_CASE", "COMMIT", "OMITTED"};
    private final DocEngine engine;
    private final RecordStores stores;
    private final ConfigApi config;

    public ForecastService(DocEngine engine, RecordStores stores, ConfigApi config) { this.engine = engine; this.stores = stores; this.config = config; }

    /** The category of an open opportunity (explicit choice, else from the stage probability). */
    public String category(Doc opp) {
        String set = Data.str(opp.data(), "forecastCategory");
        if (set != null) return set;
        long bp = Data.lng(opp.data(), "probabilityBp");
        if (bp >= config.number(CrmConfigKeys.COMMIT_FROM_BP, null)) return "COMMIT";
        if (bp >= config.number(CrmConfigKeys.BEST_CASE_FROM_BP, null)) return "BEST_CASE";
        return "PIPELINE";
    }

    private static String month(String iso) { return iso == null || iso.length() < 7 ? null : iso.substring(0, 7); }

    /** Per owner, currency and month: quota, won, commit, best case, pipeline, attainment and projection (basis points of the quota). {@code from}/{@code to} are YYYY-MM, inclusive. */
    public Map<String, Object> attainment(String from, String to, Principal by) {
        if (from == null || to == null || month(from) == null || month(to) == null || from.compareTo(to) > 0) throw new PlatformException.Invalid("Give a month range as YYYY-MM, from not after to.");
        Map<String, long[]> rows = new TreeMap<>();   // owner|currency|month -> quota, won, commit, bestCase, pipeline, omitted
        for (Doc o : engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(5000), by)) {
            String cur = Data.str(o.data(), "currency") == null ? "?" : Data.str(o.data(), "currency");
            String m, owner = Data.str(o.data(), "owner") != null ? Data.str(o.data(), "owner") : o.createdBy() == null ? "?" : o.createdBy();   // B1 (CRM-023): the owner field, which a reassignment changes, wins over the creator
            int slot;
            if ("WON".equals(o.status())) { m = month(Data.str(o.data(), "closedAt")); slot = 1; }
            else if ("OPEN".equals(o.status())) {
                m = month(Data.str(o.data(), "expectedClose"));
                slot = switch (category(o)) { case "COMMIT" -> 2; case "BEST_CASE" -> 3; case "OMITTED" -> 5; default -> 4; };
            } else continue;
            if (m == null || m.compareTo(from) < 0 || m.compareTo(to) > 0) continue;
            rows.computeIfAbsent(owner + "|" + cur + "|" + m, k -> new long[6])[slot] += o.amount();
        }
        for (Doc q : stores.of("crm").list(RecordStore.Query.of("ref." + CrmDocTypes.QUOTA).limit(5000))) {
            if (!"ACTIVE".equals(q.status())) continue;
            String m = Data.str(q.data(), "period");
            if (m == null || m.compareTo(from) < 0 || m.compareTo(to) > 0) continue;
            rows.computeIfAbsent(Data.str(q.data(), "owner") + "|" + Data.str(q.data(), "currency") + "|" + m, k -> new long[6])[0] += Data.lng(q.data(), "amount");
        }
        List<Object> out = new ArrayList<>();
        Map<String, long[]> totals = new TreeMap<>();
        for (var e : rows.entrySet()) {
            String[] k = e.getKey().split("\\|", 3);
            long[] v = e.getValue();
            Map<String, Object> r = Data.mapOf("owner", k[0], "currency", k[1], "month", k[2], "quota", v[0], "won", v[1], "commit", v[2], "bestCase", v[3], "pipeline", v[4], "omitted", v[5],
                    "attainmentBp", v[0] > 0 ? v[1] * 10_000 / v[0] : null, "projected", v[1] + v[2], "projectedBp", v[0] > 0 ? (v[1] + v[2]) * 10_000 / v[0] : null, "gapToQuota", v[0] - v[1]);
            out.add(r);
            long[] t = totals.computeIfAbsent(k[1], c -> new long[6]);
            for (int i = 0; i < 6; i++) t[i] += v[i];
        }
        List<Object> tot = new ArrayList<>();
        totals.forEach((cur, t) -> tot.add(Data.mapOf("currency", cur, "quota", t[0], "won", t[1], "commit", t[2], "bestCase", t[3], "pipeline", t[4],
                "attainmentBp", t[0] > 0 ? t[1] * 10_000 / t[0] : null, "projectedBp", t[0] > 0 ? (t[1] + t[2]) * 10_000 / t[0] : null)));
        return Data.mapOf("from", from, "to", to, "rows", out, "totals", tot, "note", "Owner = the owner of the opportunity (the creator until it is reassigned). Won counts in the month it was won, open value in its expected close month. Currencies are never added together.");
    }
}
