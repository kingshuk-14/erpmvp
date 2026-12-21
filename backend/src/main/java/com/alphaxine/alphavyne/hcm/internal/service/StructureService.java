package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Positions, job history, employee documents, global assignments and HR tasks. */
@Service
public class StructureService implements KindService {
    private final HcmCore core;
    private final OrgDirectory org;

    public StructureService(HcmCore core, OrgDirectory org) { this.core = core; this.org = org; }

    @Override public Set<String> kinds() { return Set.of(HcmDocTypes.POSITION, HcmDocTypes.JOBHISTORY, HcmDocTypes.EMPDOC, HcmDocTypes.GLOBALASSIGN, HcmDocTypes.TASK); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case HcmDocTypes.POSITION -> position(d);
            case HcmDocTypes.JOBHISTORY -> throw new PlatformException.Invalid("Job history is written by hiring, the change-job action, edits and termination; it cannot be entered by hand.");
            case HcmDocTypes.EMPDOC -> { core.activeEmployee(Data.str(d.data(), "employee")); yield d; }
            case HcmDocTypes.GLOBALASSIGN -> assignment(d);
            default -> task(d, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (d.kind()) {
            case HcmDocTypes.POSITION: {
                long n = core.incumbents(d.number(), null);
                if (n > 0) throw new PlatformException.Conflict("Position " + d.number() + " still has " + n + " incumbent(s).");
                return d;
            }
            case HcmDocTypes.GLOBALASSIGN:
                if ("activate".equals(action)) {
                    String emp = Data.str(d.data(), "employee");
                    for (Doc o : core.byField(HcmDocTypes.GLOBALASSIGN, "employee", emp))
                        if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status())) throw new PlatformException.Conflict("Employee " + emp + " already has an active assignment (" + o.number() + ").");
                    core.activeEmployee(emp);
                }
                if ("end".equals(action)) {
                    if (HcmCore.date(Data.str(p, "endDate")).isBefore(HcmCore.date(Data.str(d.data(), "startDate")))) throw new PlatformException.Invalid("The end date is before the start.");
                    return d.put("endDate", Data.str(p, "endDate"));
                }
                return d;
            case HcmDocTypes.TASK:
                if ("complete".equals(action)) {
                    boolean mine = by.username().equals(Data.str(d.data(), "assignee"));
                    if (!mine && !by.has("hcm.task.update")) throw new PlatformException.Forbidden("Only the person the task is assigned to (or HR) can mark it done.");
                    return d.put("completedBy", by.username()).put("completedOn", core.today().toString()).put("completedOnBehalf", !mine);
                }
                return d;
            default: return d;
        }
    }

    private Doc position(Doc d) {
        List<String> errors = new ArrayList<>();
        if (Data.lng(d.data(), "headcount") < 1) errors.add("The approved headcount is at least 1.");
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        String up = Data.str(d.data(), "reportsTo");
        Set<String> seen = new HashSet<>();
        for (String cur = up; cur != null; ) {
            if (cur.equals(d.number()) || !seen.add(cur)) { errors.add("The position hierarchy would contain a cycle."); break; }
            cur = core.store().find(HcmDocTypes.POSITION, cur).map(p -> Data.str(p.data(), "reportsTo")).orElse(null);
        }
        for (String n : HcmCore.csv(Data.str(d.data(), "nextPositions"))) {
            if (n.equals(d.number())) errors.add("A position cannot be its own next step.");
            else if (core.store().find(HcmDocTypes.POSITION, n).isEmpty()) errors.add("Career path: position " + n + " does not exist.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long filled = core.incumbents(d.number(), null);
        if (filled > Data.lng(d.data(), "headcount")) throw new PlatformException.Conflict("Position " + d.number() + " has " + filled + " incumbents: the headcount cannot go below that.");
        return d;
    }

    private Doc assignment(Doc d) {
        List<String> errors = new ArrayList<>();
        core.activeEmployee(Data.str(d.data(), "employee"));
        if (Data.str(d.data(), "homeCountry").equalsIgnoreCase(Data.str(d.data(), "hostCountry"))) errors.add("Home and host country are the same.");
        String end = Data.str(d.data(), "endDate");
        if (end != null && HcmCore.date(end).isBefore(HcmCore.date(Data.str(d.data(), "startDate")))) errors.add("The end is before the start.");
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            BigDecimal home = Data.dec(l, "homePct"), host = Data.dec(l, "hostPct");
            if (home.signum() < 0 || host.signum() < 0 || home.add(host).compareTo(BigDecimal.valueOf(100)) != 0) errors.add("Line " + i + ": home and host share must be non-negative and add up to 100%.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc task(Doc d, Principal by, boolean creating) {
        String emp = Data.str(d.data(), "employee");
        if (emp != null) core.employee(emp);
        if (Data.str(d.data(), "dueDate") != null) HcmCore.date(Data.str(d.data(), "dueDate"));
        return d;
    }

    /** Open tasks of a login (self-service and inbox). */
    List<Doc> openTasks(String login) { return core.store().list(RecordStore.Query.of(HcmDocTypes.TASK).status("OPEN").data("assignee", login).limit(5000)); }
}
