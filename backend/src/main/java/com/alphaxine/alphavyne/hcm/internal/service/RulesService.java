package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Configurable HR business rules (HCM-003): a rule names a document kind, an event (save or an action), up to three conditions on fields (all or any must hold) and an outcome:
 * BLOCK rejects the change with the rule's message, FLAG stamps the message on the document (ruleFlags), TASK opens an HR task for a login.
 * Rules are configuration data (Admin Console, reference kind HR_RULE); nothing is built in.
 */
@Service
public class RulesService {
    private final HcmCore core;

    public RulesService(HcmCore core) { this.core = core; }

    /** HCM-003: HR approve steps that are not chain steps by design (leave, timesheet) go through the generic approval chains when hcm.approvals.use_chains is on (default off). */
    public boolean approvalChainsFor(String kind, String action) {
        if (HcmDocTypes.EMPLOYEE.equals(kind) && ("changejob".equals(action) || "terminate".equals(action)))   // HCM-004: maker-checker on job change and termination
            return core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig.Keys.EMPLOYEE_CHAINS, null);
        if (!"approve".equals(action) || !(HcmDocTypes.LEAVE.equals(kind) || HcmDocTypes.TIMESHEET.equals(kind))) return false;
        return core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig.Keys.USE_CHAINS, null);
    }

    public Doc onSave(Doc d, Principal by) { return apply(d, "SAVE", null, by); }

    public Doc onAction(Doc d, String action, Principal by) { return apply(d, "ACTION", action, by); }

    private Doc apply(Doc dIn, String event, String action, Principal by) {
        Doc d = dIn;
        if (HcmDocTypes.TASK.equals(d.kind())) return d;
        if ("SAVE".equals(event) && d.data().containsKey("ruleFlags")) { Map<String, Object> m = new java.util.LinkedHashMap<>(d.data()); m.remove("ruleFlags"); d = d.withData(m); }
        List<Doc> hit = new ArrayList<>();
        boolean extended = core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config.RULES_SET, null);   // HCM-022: SET outcome and @field comparison only while switched on
        for (Doc r : core.refs(HcmDocTypes.R_HR_RULE)) {
            if (!extended && "SET".equals(Data.str(r.data(), "outcome"))) continue;
            Map<String, Object> f = r.data();
            if (!d.kind().equals(Data.str(f, "docKind")) || !event.equals(Data.str(f, "event"))) continue;
            if ("ACTION".equals(event) && Data.str(f, "action") != null && !Data.str(f, "action").equals(action)) continue;
            if (matches(f, d, extended)) hit.add(r);
        }
        if (hit.isEmpty()) return d;
        List<String> blocks = new ArrayList<>();
        for (Doc r : hit) if ("BLOCK".equals(Data.str(r.data(), "outcome"))) blocks.add(Data.str(r.data(), "message"));
        if (!blocks.isEmpty()) throw new PlatformException.Invalid(blocks);
        List<Object> flags = new ArrayList<>();
        for (Doc r : hit) {
            String outcome = Data.str(r.data(), "outcome");
            if ("SET".equals(outcome)) d = set(d, r.data());
            if ("FLAG".equals(outcome)) flags.add(Data.mapOf("rule", r.number(), "message", Data.str(r.data(), "message")));
            if ("TASK".equals(outcome) && Data.str(r.data(), "assignee") != null) {
                String source = d.kind() + " " + d.number() + " / rule " + r.number();
                boolean exists = core.all(HcmDocTypes.TASK, "OPEN").stream().anyMatch(t -> source.equals(Data.str(t.data(), "source")));
                if (!exists) {
                    Map<String, Object> t = Data.mapOf("title", Data.str(r.data(), "message"), "assignee", Data.str(r.data(), "assignee"), "category", "RULE", "source", source, "dueDate", core.today().plusDays(7).toString());
                    String emp = HcmDocTypes.EMPLOYEE.equals(d.kind()) ? d.number() : Data.str(d.data(), "employee");
                    if (emp != null) t.put("employee", emp);
                    core.insert(HcmDocTypes.TASK, "OPEN", null, t, by.username());
                }
            }
        }
        return flags.isEmpty() ? d : d.put("ruleFlags", flags);
    }

    /** The rule's conditions (the first plus the optional second and third) combined with ALL (default) or ANY. Rules with only the first condition behave as before. */
    static boolean matches(Map<String, Object> rule, Doc d) { return matches(rule, d, false); }

    private static final java.util.Set<String> PROTECTED = java.util.Set.of("number", "status", "employee", "userName", "ruleFlags", "lines", "version");

    /** HCM-022: write a constant or a copy of another field into the document. Identity and workflow fields are never written; an empty copy leaves the field as it is. */
    private static Doc set(Doc d, Map<String, Object> rule) {
        String field = Data.str(rule, "setField"), value = Data.str(rule, "setValue");
        if (field == null || value == null || PROTECTED.contains(field)) return d;
        Object v = value.startsWith("@") ? d.data().get(value.substring(1)) : value;
        if (v == null) return d;
        return d.put(field, v);
    }

    static boolean matches(Map<String, Object> rule, Doc d, boolean extended) {
        boolean any = "ANY".equals(Data.str(rule, "match"));
        boolean result = !any;
        for (String sfx : new String[] {"", "2", "3"}) {
            if (Data.str(rule, "field" + sfx) == null) continue;
            boolean c = condition(Data.str(rule, "field" + sfx), Data.str(rule, "op" + sfx), Data.str(rule, "value" + sfx), d, extended);
            if (any) result |= c; else result &= c;
        }
        return result;
    }

    private static boolean condition(String field, String op, String want, Doc d, boolean extended) {
        if (extended && want != null && want.startsWith("@")) { Object o = d.data().get(want.substring(1)); want = o == null ? null : String.valueOf(o); }   // compare with another field of the same document
        Object raw = d.data().get(field);
        String have = raw == null ? null : Data.str(d.data(), field);
        if (op == null) return false;
        switch (op) {
            case "EMPTY": return have == null;
            case "NOT_EMPTY": return have != null;
            case "EQ": return have != null && have.equals(want);
            case "NE": return have == null || !have.equals(want);
            case "IN": return have != null && want != null && Arrays.stream(want.split(",")).map(String::trim).anyMatch(have::equals);
            default:
                if (have == null || want == null) return false;
                try {
                    int c = new BigDecimal(have).compareTo(new BigDecimal(want));
                    return switch (op) { case "GT" -> c > 0; case "GE" -> c >= 0; case "LT" -> c < 0; case "LE" -> c <= 0; default -> false; };
                } catch (NumberFormatException e) { return false; }
        }
    }
}
