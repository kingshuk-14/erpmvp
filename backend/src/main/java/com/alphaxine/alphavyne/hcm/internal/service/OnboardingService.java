package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Onboarding cases (HCM-010, HCM-011): tasks come from configured templates; pre-boarding must be finished before day one. */
@Service("hcmOnboardingService")   // explicit: src.internal.service.OnboardingService has the same simple name
public class OnboardingService implements KindService {
    private final HcmCore core;

    public OnboardingService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(HcmDocTypes.ONBOARDING); }

    private String login(String employee) { return employee == null ? null : Data.str(core.employee(employee).data(), "userName"); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        String emp = Data.str(d.data(), "employee");
        Doc e = core.activeEmployee(emp);
        for (String k : new String[] {"buddy", "mentor"}) {
            String v = Data.str(d.data(), k);
            if (v == null) continue;
            if (v.equals(emp)) errors.add("The " + k + " cannot be the new hire.");
            else if (!"ACTIVE".equals(core.employee(v).status())) errors.add("The " + k + " has left the company.");
        }
        if (creating) for (Doc o : core.byField(HcmDocTypes.ONBOARDING, "employee", emp)) if (!"CANCELLED".equals(o.status()) && !o.number().equals(d.number())) errors.add("Employee " + emp + " already has onboarding case " + o.number() + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (!creating) return d;
        return makeTasks(d, e, by);
    }

    /** Creates the tasks of the configured templates that the case does not have yet; tasks whose owner has no login are listed on the case. */
    private Doc makeTasks(Doc d, Doc e, Principal by) {
        String emp = e.number();
        LocalDate joining = HcmCore.date(Data.str(e.data(), "joiningDate"));
        String fallback = HcmCore.nz(core.config().string(HcmModuleConfig.Keys.ONB_FALLBACK, null));
        java.util.Set<String> have = new java.util.HashSet<>();
        for (Doc t : core.byField(HcmDocTypes.TASK, "onboarding", d.number())) have.add(Data.str(t.data(), "source"));
        List<Object> unowned = new ArrayList<>();
        long made = 0;
        for (Doc t : core.refs(HcmDocTypes.R_ONBOARDING_TASK).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList()) {
            String source = "Onboarding " + d.number() + " / " + t.number();
            if (have.contains(source)) continue;
            Map<String, Object> f = t.data();
            String assignee = switch (Data.str(f, "owner")) {
                case "NEW_HIRE" -> Data.str(e.data(), "userName");
                case "MANAGER" -> login(Data.str(e.data(), "manager"));
                case "BUDDY" -> login(Data.str(d.data(), "buddy"));
                default -> Data.str(f, "assignee");
            };
            if (assignee == null && !fallback.isBlank()) assignee = fallback;
            if (assignee == null) { unowned.add(Data.str(f, "name")); continue; }
            core.insert(HcmDocTypes.TASK, "OPEN", null, Data.mapOf("title", Data.str(f, "name"), "assignee", assignee, "employee", emp, "dueDate", joining.plusDays(Data.lng(f, "offsetDays")).toString(), "category", "ONBOARDING",
                    "source", source, "onboarding", d.number(), "phase", Data.str(f, "phase"), "mandatory", Data.bool(f, "mandatory"), "kind", Data.str(f, "kind")), by.username());
            made++;
            String kind = Data.str(f, "kind");
            if ("ACCESS".equals(kind) || "EQUIPMENT".equals(kind))   // hand-off to IT/facilities provisioning: recorded; nothing is provisioned until an adapter is connected (A-22, A-603)
                core.dispatch("PROVISIONING", Data.str(f, "name") + " for " + Data.str(e.data(), "name"), "Employee " + emp + ", start " + joining + ", " + kind + ", due " + joining.plusDays(Data.lng(f, "offsetDays")), assignee, HcmDocTypes.ONBOARDING, d.number(), by.username());
        }
        long before = d.data().get("tasksCreated") == null ? 0 : Data.lng(d.data(), "tasksCreated");
        return d.put("startDate", joining.toString()).put("tasksCreated", before + made).put("tasksWithoutOwner", unowned);
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        List<Doc> tasks = core.byField(HcmDocTypes.TASK, "onboarding", d.number());
        switch (action) {
            case "refresh": return makeTasks(d, core.employee(Data.str(d.data(), "employee")), by);
            case "start": {
                List<String> open = tasks.stream().filter(t -> "OPEN".equals(t.status()) && Data.bool(t.data(), "mandatory") && "PRE_BOARDING".equals(Data.str(t.data(), "phase"))).map(t -> Data.str(t.data(), "title")).toList();
                if (!open.isEmpty()) throw new PlatformException.Invalid("Pre-boarding is not finished. Open required tasks: " + String.join("; ", open));
                return d.put("startedOn", core.today().toString());
            }
            case "complete": {
                List<String> open = tasks.stream().filter(t -> "OPEN".equals(t.status()) && Data.bool(t.data(), "mandatory")).map(t -> Data.str(t.data(), "title")).toList();
                if (!open.isEmpty()) throw new PlatformException.Invalid("Required tasks are still open: " + String.join("; ", open));
                return d.put("completedOn", core.today().toString());
            }
            default:
                for (Doc t : tasks) if ("OPEN".equals(t.status())) core.save(t.withStatus("CANCELLED"), by.username());
                return d;
        }
    }
}
