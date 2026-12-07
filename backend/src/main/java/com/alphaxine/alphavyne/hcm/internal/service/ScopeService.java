package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Row-level visibility for people data. Document permissions are per type, so on top of them a person sees only their own records and those of the
 * people below them in the reporting line, unless they hold {@code hcm.scope.all} (HR, auditors). Pay and equity are visible to the person and HR only;
 * feedback follows its visibility setting (an author-only note is never shown to anybody else, HR included).
 */
@Service
public class ScopeService {
    private static final Set<String> TEAM_KINDS = Set.of(LEAVE, TIMESHEET, REVIEW, CASSESS, IDP, ENROLMENT, EMPDOC, JOBHISTORY, ONBOARDING, CPLAN);
    private static final Set<String> PRIVATE_KINDS = Set.of(SALARY, EQUITY, GLOBALASSIGN, EQEVENT);
    private final HcmCore core;

    public ScopeService(HcmCore core) { this.core = core; }

    public boolean canSeeEmployee(Principal by, String employee) {
        if (core.isAll(by)) return true;
        Optional<Doc> me = core.employeeOf(by);
        return me.isPresent() && (me.get().number().equals(employee) || core.teamOf(me.get().number()).contains(employee));
    }

    public boolean isSelf(Principal by, String employee) { return core.employeeOf(by).map(e -> e.number().equals(employee)).orElse(false); }

    public boolean visible(Principal by, Doc d) {
        String k = d.kind();
        if (k.equals(SURVEYRESP)) return core.isAll(by);
        if (k.equals(FEEDBACK)) return feedbackVisible(by, d);
        if (k.equals(TASK)) {
            String emp = Data.str(d.data(), "employee");
            return core.isAll(by) || by.username().equals(Data.str(d.data(), "assignee")) || (emp != null && canSeeEmployee(by, emp));
        }
        if (k.equals(GOAL)) { String emp = Data.str(d.data(), "employee"); return emp == null || canSeeEmployee(by, emp); }
        if (k.equals(EMPDOC) && Data.bool(d.data(), "confidential")) return core.isAll(by) || isSelf(by, Data.str(d.data(), "employee"));
        if (PRIVATE_KINDS.contains(k)) return core.isAll(by) || isSelf(by, Data.str(d.data(), "employee"));
        if (TEAM_KINDS.contains(k)) return canSeeEmployee(by, Data.str(d.data(), "employee"));
        return true;
    }

    private boolean feedbackVisible(Principal by, Doc d) {
        Optional<Doc> me = core.employeeOf(by);
        if (me.isEmpty()) return false;
        String n = me.get().number(), from = Data.str(d.data(), "fromEmployee"), to = Data.str(d.data(), "toEmployee");
        if (n.equals(from)) return true;
        return switch (Data.str(d.data(), "visibility")) {
            case "AUTHOR_ONLY" -> false;
            case "RECIPIENT" -> n.equals(to);
            default -> n.equals(to) || core.teamOf(n).contains(to);
        };
    }

    /** The document as the viewer may see it: self-declared gender is shown only to holders of the diversity permission. */
    public Doc redact(Principal by, Doc d) {
        if (EMPLOYEE.equals(d.kind()) && !core.isAll(by) && !isSelf(by, d.number())) d = CountryData.redact(core, d);   // confidential country-specific fields: HR and the person only
        if (EMPLOYEE.equals(d.kind()) && d.data().containsKey("gender") && !by.has("hcm.diversity.read") && !isSelf(by, d.number())) {
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.remove("gender");
            return d.withData(m);
        }
        return d;
    }
}
