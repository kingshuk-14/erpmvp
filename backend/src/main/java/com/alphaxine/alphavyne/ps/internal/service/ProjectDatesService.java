package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Basic, forecast and actual dates of WBS elements (PS-005) and the B1 element attributes. The basic dates are the planned dates; the forecast dates are the project manager's current expectation; the actual dates are
 * what happened. The slip is the forecast (or actual) finish less the planned finish in calendar days. Validation of the new attributes lives here ({@link #validate}) and is called from the project's save hook:
 * dates must be real and in order, an actual finish needs an actual start (and with {@code ps.dates.strict_actuals} on, no actual date may lie in the future), a method other than MANUAL needs
 * {@code ps.progress.methods_enabled}, EFFORT needs an estimate.
 */
@Service
public class ProjectDatesService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public ProjectDatesService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    private static LocalDate date(Map<String, Object> l, String f, List<String> errors) {
        String s = Data.str(l, f);
        if (s == null) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { errors.add("WBS element " + Data.str(l, "wbs") + ": " + f + " is not a date (2026-11-30)."); return null; }
    }

    /** Checks the B1 attributes of the lines; adds a message per problem. */
    public static void validate(List<Map<String, Object>> lines, boolean methodsEnabled, boolean strictActuals, LocalDate today, List<String> errors) {
        for (Map<String, Object> l : lines) {
            String w = Data.str(l, "wbs");
            LocalDate fs = date(l, "forecastStart", errors), ff = date(l, "forecastFinish", errors), as = date(l, "actualStart", errors), af = date(l, "actualFinish", errors);
            if (fs != null && ff != null && ff.isBefore(fs)) errors.add("WBS element " + w + ": the forecast finish is before the forecast start.");
            if (as != null && af != null && af.isBefore(as)) errors.add("WBS element " + w + ": the actual finish is before the actual start.");
            if (af != null && as == null) errors.add("WBS element " + w + ": an actual finish needs an actual start.");
            if (strictActuals && ((as != null && as.isAfter(today)) || (af != null && af.isAfter(today)))) errors.add("WBS element " + w + ": an actual date lies in the future.");
            String m = Data.str(l, "progressMethod");
            if (m != null && !"MANUAL".equals(m) && !methodsEnabled) errors.add("WBS element " + w + ": progress method " + m + " needs the configuration ps.progress.methods_enabled.");
            if ("EFFORT".equals(m) && Data.lng(l, "estimatedHours") <= 0) errors.add("WBS element " + w + ": progress method EFFORT needs the estimated hours.");
            if (l.get("weight") != null && Data.lng(l, "weight") < 0) errors.add("WBS element " + w + ": the weight must not be negative.");
        }
    }

    public void validate(Doc project, List<Map<String, Object>> lines, List<String> errors) {
        validate(lines, config.bool(PsB1.CFG_PROGRESS_METHODS, project.companyCode()), config.bool(PsB1.CFG_DATES_STRICT, project.companyCode()), LocalDate.now(clock), errors);
    }

    public Map<String, Object> report(String project) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        LocalDate today = LocalDate.now(clock), pStart = LocalDate.parse(Data.str(prj.data(), "startDate")), pEnd = LocalDate.parse(Data.str(prj.data(), "endDate"));
        List<Map<String, Object>> rows = new ArrayList<>(); int late = 0;
        for (Map<String, Object> l : Data.lines(prj.data())) {
            LocalDate ps = Data.str(l, "start") == null ? pStart : LocalDate.parse(Data.str(l, "start")), pf = Data.str(l, "finish") == null ? pEnd : LocalDate.parse(Data.str(l, "finish"));
            LocalDate fs = Data.str(l, "forecastStart") == null ? null : LocalDate.parse(Data.str(l, "forecastStart")), ff = Data.str(l, "forecastFinish") == null ? null : LocalDate.parse(Data.str(l, "forecastFinish"));
            LocalDate as = Data.str(l, "actualStart") == null ? null : LocalDate.parse(Data.str(l, "actualStart")), af = Data.str(l, "actualFinish") == null ? null : LocalDate.parse(Data.str(l, "actualFinish"));
            LocalDate expected = af != null ? af : ff != null ? ff : pf;
            long slip = ChronoUnit.DAYS.between(pf, expected);
            boolean overdue = af == null && pf.isBefore(today) && (ff == null || ff.isBefore(today));
            if (overdue) late++;
            rows.add(Data.mapOf("wbs", Data.str(l, "wbs"), "name", Data.str(l, "name"), "plannedStart", ps.toString(), "plannedFinish", pf.toString(), "forecastStart", fs == null ? null : fs.toString(), "forecastFinish", ff == null ? null : ff.toString(),
                    "actualStart", as == null ? null : as.toString(), "actualFinish", af == null ? null : af.toString(), "slipDays", slip, "overdue", overdue,
                    "startVarianceDays", as == null ? null : ChronoUnit.DAYS.between(ps, as)));
        }
        return Data.mapOf("project", project, "asOf", today.toString(), "rows", rows, "overdueElements", late,
                "note", "Slip = actual finish, else forecast finish, else planned finish, less the planned finish. An element is overdue when its planned finish has passed, it has no actual finish and no later forecast.");
    }
}
