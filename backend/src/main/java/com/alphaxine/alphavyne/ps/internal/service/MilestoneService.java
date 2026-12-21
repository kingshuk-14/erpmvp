package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Milestones with a type (PS-008, SAP milestone usage and trend analysis): a billing plan milestone may carry a milestone type (billing, progress, customer approval, internal), a forecast date whose
 * every change is kept as the milestone trend, and, when its type says so, publishes a {@code ps.milestone.achieved} event when it is achieved so that workflow rules and integrations can react.
 */
@Service
public class MilestoneService {
    private final RecordStores stores;
    private final EventPublisher events;
    private final Clock clock;

    public MilestoneService(RecordStores stores, EventPublisher events, Clock clock) { this.stores = stores; this.events = events; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    /** Records a new forecast date for a milestone (action reforecast); the old date is kept in the line's trend. */
    public Doc reforecast(Doc plan, Map<String, Object> p, Principal by) {
        List<Map<String, Object>> lines = Data.lines(plan.data());
        Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == Data.lng(p, "line")).findFirst().orElseThrow(() -> new PlatformException.Invalid("The plan has no milestone line " + Data.lng(p, "line") + "."));
        if (Boolean.TRUE.equals(l.get("achieved"))) throw new PlatformException.Invalid("Milestone " + Data.lng(l, "lineNo") + " is already achieved.");
        String from = Data.str(l, "forecastDate") != null ? Data.str(l, "forecastDate") : Data.str(l, "dueDate");
        List<Object> trend = l.get("trend") instanceof List<?> t ? new ArrayList<>((List<Object>) (List<?>) t) : new ArrayList<>();
        trend.add(Data.mapOf("on", LocalDate.now(clock).toString(), "by", by.username(), "from", from == null ? "" : from, "to", Data.str(p, "on"), "reason", Data.str(p, "reason")));
        l.put("trend", trend);
        l.put("forecastDate", Data.str(p, "on"));
        Map<String, Object> m = new LinkedHashMap<>(plan.data());
        m.put("lines", lines);
        return plan.withData(m);
    }

    /** After a milestone is marked achieved: publish the event when its type asks for it. */
    public void afterAchieve(Doc plan, Map<String, Object> p) {
        for (Map<String, Object> l : Data.lines(plan.data())) {
            if (Data.lng(l, "lineNo") != Data.lng(p, "line")) continue;
            String type = Data.str(l, "milestoneType");
            if (type == null) return;
            Doc t = store().find("ref." + PsA1Types.MILESTONE_TYPE, type).orElse(null);
            if (t == null || !"ACTIVE".equals(t.status()) || !Data.bool(t.data(), "publishEvent")) return;
            events.publish("ps.milestone.achieved", plan.companyCode(), Data.mapOf("plan", plan.number(), "project", Data.str(plan.data(), "project"), "line", Data.lng(l, "lineNo"), "name", Data.str(l, "name"), "type", type, "usage", Data.str(t.data(), "usage"), "achievedOn", Data.str(l, "achievedOn")));
            return;
        }
    }

    /** Planned, forecast and actual dates of every milestone of the project with the slippage in days and the history of forecast changes. */
    public Map<String, Object> trend(String project) {
        LocalDate today = LocalDate.now(clock);
        List<Object> rows = new ArrayList<>();
        long late = 0, slipping = 0, achievedLate = 0, onTrack = 0, achievedOnTime = 0, noDate = 0;
        for (Doc plan : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", project).limit(100))) {
            if ("CANCELLED".equals(plan.status())) continue;
            for (Map<String, Object> l : Data.lines(plan.data())) {
                String due = Data.str(l, "dueDate"), fc = Data.str(l, "forecastDate") != null ? Data.str(l, "forecastDate") : due, ach = Data.str(l, "achievedOn");
                LocalDate dueD = due == null ? null : LocalDate.parse(due);
                String state;
                Long slip = null;
                if (dueD == null) { state = ach != null ? "ACHIEVED" : "NO_DATE"; noDate++; }
                else if (ach != null) { slip = ChronoUnit.DAYS.between(dueD, LocalDate.parse(ach)); state = slip > 0 ? "ACHIEVED_LATE" : "ACHIEVED_ON_TIME"; if (slip > 0) achievedLate++; else achievedOnTime++; }
                else {
                    slip = ChronoUnit.DAYS.between(dueD, LocalDate.parse(fc));
                    if (LocalDate.parse(fc).isBefore(today)) { state = "LATE"; late++; slip = ChronoUnit.DAYS.between(dueD, today); }
                    else if (slip > 0) { state = "SLIPPING"; slipping++; } else { state = "ON_TRACK"; onTrack++; }
                }
                rows.add(Data.mapOf("plan", plan.number(), "line", Data.lng(l, "lineNo"), "name", Data.str(l, "name"), "type", Data.str(l, "milestoneType") == null ? "" : Data.str(l, "milestoneType"), "planned", due == null ? "" : due, "forecast", fc == null ? "" : fc,
                        "achievedOn", ach == null ? "" : ach, "slipDays", slip, "state", state, "changes", l.get("trend") instanceof List<?> t ? (long) t.size() : 0L, "history", l.get("trend") == null ? new ArrayList<>() : l.get("trend")));
            }
        }
        return Data.mapOf("project", project, "asOf", today.toString(), "rows", rows, "summary", Data.mapOf("onTrack", onTrack, "slipping", slipping, "late", late, "achievedOnTime", achievedOnTime, "achievedLate", achievedLate, "noDate", noDate));
    }
}
