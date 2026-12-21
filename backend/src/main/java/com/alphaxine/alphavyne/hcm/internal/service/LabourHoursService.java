package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.TIMESHEET;

import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Worked time of approved timesheets for PS/PP labour (HCM-021): hours by employee, day and activity; no pay rates. */
@Service
public class LabourHoursService implements LabourHoursApi {
    private final HcmCore core;

    public LabourHoursService(HcmCore core) { this.core = core; }

    @Override public List<Entry> approvedHours(String activityPrefix, LocalDate from, LocalDate to) {
        String prefix = activityPrefix == null ? "" : activityPrefix.trim();
        List<Entry> out = new ArrayList<>();
        for (Doc t : core.all(TIMESHEET, "APPROVED")) {
            for (Map<String, Object> l : Data.lines(t.data())) {
                LocalDate day = LocalDate.parse(Data.str(l, "date"));
                String act = Data.str(l, "activity");
                if ((from != null && day.isBefore(from)) || (to != null && day.isAfter(to)) || (!prefix.isEmpty() && !act.startsWith(prefix))) continue;
                out.add(new Entry(Data.str(t.data(), "employee"), day, act, Data.lng(l, "hoursMilli"), t.number(), Data.str(t.data(), "gradeAtApproval"), l.get("billable") instanceof Boolean b ? b : null));
            }
        }
        out.sort(java.util.Comparator.comparing(Entry::date).thenComparing(Entry::employee).thenComparing(Entry::activity));
        return out;
    }
}
