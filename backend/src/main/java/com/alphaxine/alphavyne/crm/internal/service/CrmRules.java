package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Business rules of the CRM documents: lead scoring (a configurable points table), opportunity amount and stage probability, ticket SLA deadlines. */
@Service
public class CrmRules {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public CrmRules(RecordStores stores, ConfigApi config, Clock clock) {
        this.stores = stores;
        this.config = config;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("crm"); }

    private Doc activeRef(String kind, String code) {
        Optional<Doc> r = store().find("ref." + kind, code);
        if (r.isEmpty() || !"ACTIVE".equals(r.get().status())) throw new PlatformException.Invalid("'" + code + "' is not an active " + kind.toLowerCase().replace('_', ' ') + "; maintain it under Admin Console, Module configuration.");
        return r.get();
    }

    // ---- leads ------------------------------------------------------------------------------------------------------------------------------

    /** Score, band and the reasons for every point, from the configured weights. A leading explanation, not a prediction. */
    public Doc scoreLead(Doc d) {
        List<Map<String, Object>> reasons = new ArrayList<>();
        long score = 0;
        Map<String, Object> m = d.data();
        if (Data.str(m, "email") != null) { long p = config.number(CrmConfigKeys.PTS_EMAIL, null); score += p; reasons.add(Data.mapOf("rule", "email given", "points", p)); }
        if (Data.str(m, "phone") != null) { long p = config.number(CrmConfigKeys.PTS_PHONE, null); score += p; reasons.add(Data.mapOf("rule", "phone given", "points", p)); }
        if (Data.str(m, "organisation") != null) { long p = config.number(CrmConfigKeys.PTS_ORG, null); score += p; reasons.add(Data.mapOf("rule", "organisation given", "points", p)); }
        String src = Data.str(m, "source");
        if (src != null) { long p = config.number(CrmConfigKeys.SRC_PREFIX + src.toLowerCase(), null); score += p; reasons.add(Data.mapOf("rule", "source " + src, "points", p)); }
        long threshold = config.number(CrmConfigKeys.VALUE_MIN, null);
        if (threshold > 0 && m.get("estimatedValue") != null && Data.lng(m, "estimatedValue") >= threshold) { long p = config.number(CrmConfigKeys.PTS_VALUE, null); score += p; reasons.add(Data.mapOf("rule", "estimated value at least " + threshold, "points", p)); }
        if (d.number() != null && !d.number().isBlank()) {
            long done = store().list(RecordStore.Query.of(CrmDocTypes.ACTIVITY).status("DONE").data("relatedNumber", d.number()).limit(500)).stream().filter(a -> "LEAD".equals(Data.str(a.data(), "relatedKind"))).count();
            long p = Math.min(done * config.number(CrmConfigKeys.PTS_ACTIVITY, null), config.number(CrmConfigKeys.ACTIVITY_CAP, null));
            if (p > 0) { score += p; reasons.add(Data.mapOf("rule", done + " completed activities", "points", p)); }
        }
        score = Math.max(0, Math.min(100, score));
        String band = score >= config.number(CrmConfigKeys.HOT, null) ? "HOT" : score >= config.number(CrmConfigKeys.WARM, null) ? "WARM" : "COLD";
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.put("score", score); out.put("scoreBand", band); out.put("scoreReasons", reasons);
        return d.withData(out);
    }

    public Doc leadBeforeSave(Doc d) {
        String email = Data.str(d.data(), "email");
        if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new PlatformException.Invalid("The email address '" + email + "' is not valid.");
        return scoreLead(d);
    }

    // ---- opportunities ------------------------------------------------------------------------------------------------------------------------

    public Doc opportunityBeforeSave(Doc d) {
        Doc stage = activeRef(CrmDocTypes.PIPELINE_STAGE, Data.str(d.data(), "stage"));
        List<Map<String, Object>> lines = Data.lines(d.data());
        long total = 0;
        List<String> errors = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errors.add("Line " + i + ": the quantity must be positive.");
            if (Data.lng(l, "unitPrice") < 0) errors.add("Line " + i + ": the price must not be negative.");
            l.put("qtyMilli", q);
            long v = Qty.value(q, Data.lng(l, "unitPrice"));
            l.put("netAmount", v);
            total += v;
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (lines.isEmpty()) total = d.data().get("estimatedValue") == null ? 0 : Data.lng(d.data(), "estimatedValue");
        return withStage(d, stage, total, lines);
    }

    private Doc withStage(Doc d, Doc stage, long total, List<Map<String, Object>> lines) {
        long bp = Data.lng(stage.data(), "probabilityBp");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (!lines.isEmpty()) m.put("lines", lines);
        m.put("stageName", Data.str(stage.data(), "name")); m.put("probabilityBp", bp); m.put("weightedAmount", Math.round(total * bp / 10000.0));
        return d.withData(m).withAmount(total);
    }

    public Doc opportunityTransition(Doc d, String action, Map<String, Object> params) {
        switch (action) {
            case "set_stage": {
                Doc stage = activeRef(CrmDocTypes.PIPELINE_STAGE, Data.str(params, "stage"));
                Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("stage", stage.number());
                return withStage(d.withData(m), stage, d.amount(), Data.lines(d.data()));
            }
            case "win": {
                if (d.partnerId() == null) throw new PlatformException.Invalid("Set the customer account on the opportunity before marking it won; the sales hand-off needs it.");
                Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("probabilityBp", 10000L); m.put("weightedAmount", d.amount()); m.put("closedAt", Instant.now(clock).toString());
                return d.withData(m);
            }
            case "lose": {
                Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("probabilityBp", 0L); m.put("weightedAmount", 0L); m.put("lostReason", Data.str(params, "reason")); m.put("closedAt", Instant.now(clock).toString());
                return d.withData(m);
            }
            case "to_quotation": case "to_order": {
                List<Object> docs = d.data().get("salesDocuments") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
                docs.add(Data.str(params, "salesDocument"));
                return d.put("salesDocuments", docs);
            }
            default: return d;
        }
    }

    // ---- service tickets ------------------------------------------------------------------------------------------------------------------------

    public Doc ticketBeforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        Instant now = Instant.now(clock);
        Doc policy = null;
        String code = Data.str(d.data(), "slaPolicy");
        if (code != null) policy = activeRef(CrmDocTypes.SLA_POLICY, code);
        else {
            String pr = Data.str(d.data(), "priority");
            policy = store().list(RecordStore.Query.of("ref." + CrmDocTypes.SLA_POLICY).status("ACTIVE").limit(200)).stream().filter(p -> pr.equals(Data.str(p.data(), "priority"))).findFirst().orElse(null);
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("openedAt", now.toString());
        if (policy != null) {
            m.put("slaPolicy", policy.number());
            m.put("respondBy", now.plus(Duration.ofHours(Data.lng(policy.data(), "responseHours"))).toString());
            m.put("resolveBy", now.plus(Duration.ofHours(Data.lng(policy.data(), "resolveHours"))).toString());
        }
        return d.withData(m);
    }

    public Doc ticketTransition(Doc d, String action, Map<String, Object> params) {
        Instant now = Instant.now(clock);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        switch (action) {
            case "start": m.put("firstResponseAt", now.toString()); break;
            case "resolve":
                m.putIfAbsent("firstResponseAt", now.toString());
                m.put("resolvedAt", now.toString()); m.put("resolution", Data.str(params, "resolution"));
                if (Data.str(m, "respondBy") != null) m.put("responseSlaMet", !Instant.parse(Data.str(m, "firstResponseAt")).isAfter(Instant.parse(Data.str(m, "respondBy"))));
                if (Data.str(m, "resolveBy") != null) m.put("resolveSlaMet", !now.isAfter(Instant.parse(Data.str(m, "resolveBy"))));
                break;
            case "reopen": m.remove("resolvedAt"); m.remove("resolveSlaMet"); m.put("reopened", Data.lng(m, "reopened") + 1); break;
            default: break;
        }
        return d.withData(m);
    }

    /** SLA position of an unresolved ticket now: OK, AT_RISK (the configured share of the window has elapsed) or BREACHED, for the response and the resolution deadline. */
    public Map<String, Object> slaState(Doc t) {
        Instant now = Instant.now(clock);
        long risk = config.number(CrmConfigKeys.AT_RISK, null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("number", t.number()); out.put("customer", t.partnerId()); out.put("subject", Data.str(t.data(), "subject")); out.put("priority", Data.str(t.data(), "priority")); out.put("status", t.status());
        out.put("respondBy", Data.str(t.data(), "respondBy")); out.put("resolveBy", Data.str(t.data(), "resolveBy"));
        out.put("response", Data.str(t.data(), "firstResponseAt") != null ? "DONE" : state(now, Data.str(t.data(), "openedAt"), Data.str(t.data(), "respondBy"), risk));
        out.put("resolution", state(now, Data.str(t.data(), "openedAt"), Data.str(t.data(), "resolveBy"), risk));
        return out;
    }

    private static String state(Instant now, String opened, String by, long riskPct) {
        if (by == null || opened == null) return "NO_SLA";
        Instant o = Instant.parse(opened), b = Instant.parse(by);
        if (now.isAfter(b)) return "BREACHED";
        long total = Duration.between(o, b).toSeconds(), used = Duration.between(o, now).toSeconds();
        return total > 0 && used * 100 >= total * riskPct ? "AT_RISK" : "OK";
    }

    // ---- campaigns ------------------------------------------------------------------------------------------------------------------------

    public Doc campaignBeforeSave(Doc d) {
        String a = Data.str(d.data(), "startDate"), b = Data.str(d.data(), "endDate");
        if (a != null && b != null && LocalDate.parse(b).isBefore(LocalDate.parse(a))) throw new PlatformException.Invalid("The end date is before the start date.");
        return d;
    }
}
