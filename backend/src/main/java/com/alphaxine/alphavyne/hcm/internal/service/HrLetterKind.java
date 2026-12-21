package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.api.HcmW3Types;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * HR letters (HCM-017 employee documents, HCM-071 experience and relieving letters): text from a company-entered template with whitelisted merge fields. An unknown {field} is an error,
 * never left in the letter. No wording ships. Experience and relieving letters need a person who has left (hcm.letters.exit_letters_need_exit). Pay is not a merge field.
 */
@Service
public class HrLetterKind implements KindService {
    static final Pattern FIELD = Pattern.compile("\\{([A-Za-z]+)\\}");
    static final Set<String> FIELDS = Set.of("name", "employeeNumber", "position", "department", "costCentre", "companyCode", "employmentType", "joiningDate", "lastDay", "manager", "today", "signatory");
    private final HcmCore core;

    public HrLetterKind(HcmCore core) { this.core = core; }

    private void require() { if (!core.config().bool(HcmW3Config.LETTERS, null)) throw new PlatformException.Conflict("Letters are switched off (" + HcmW3Config.LETTERS + ")."); }

    @Override public Set<String> kinds() { return Set.of(HcmW3Types.HRLETTER); }

    /** The template text with the employee's values; values come from the record, never from the caller. */
    String render(String text, Doc emp, String signatory, List<String> errors) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("name", String.valueOf(Data.str(emp.data(), "name"))); v.put("employeeNumber", emp.number());
        for (String k : new String[] {"position", "department", "costCentre", "companyCode", "employmentType", "joiningDate", "lastDay"}) v.put(k, HcmCore.nz(Data.str(emp.data(), k)));
        String mgr = Data.str(emp.data(), "manager");
        v.put("manager", mgr == null ? "" : core.store().find(EMPLOYEE, mgr).map(m -> String.valueOf(Data.str(m.data(), "name"))).orElse(""));
        v.put("today", core.today().toString()); v.put("signatory", HcmCore.nz(signatory));
        Matcher m = FIELD.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String k = m.group(1);
            if (!FIELDS.contains(k)) { errors.add("{" + k + "} is not a merge field of letters (allowed: " + String.join(", ", new java.util.TreeSet<>(FIELDS)) + ")."); continue; }
            m.appendReplacement(out, Matcher.quoteReplacement(v.get(k)));
        }
        m.appendTail(out);
        return out.toString();
    }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        require();
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        Doc tpl = core.ref(HcmW3Types.R_LETTER_TEMPLATE, Data.str(d.data(), "template")).orElseThrow(() -> new PlatformException.Invalid("Letter template " + Data.str(d.data(), "template") + " does not exist."));
        String type = Data.str(tpl.data(), "letterType");
        if (creating && Set.of("EXPERIENCE", "RELIEVING").contains(type) && core.config().bool(HcmW3Config.LETTER_REQUIRE_EXIT, null) && !"TERMINATED".equals(emp.status()))
            throw new PlatformException.Conflict("An " + type.toLowerCase() + " letter is written for a person who has left; " + emp.number() + " is " + emp.status() + ".");
        List<String> errors = new ArrayList<>();
        Doc out = d;
        if (creating || Data.str(d.data(), "body") == null) {
            String subject = render(Data.str(tpl.data(), "subject"), emp, Data.str(d.data(), "signatory"), errors), body = render(Data.str(tpl.data(), "body"), emp, Data.str(d.data(), "signatory"), errors);
            if (!errors.isEmpty()) throw new PlatformException.Invalid(new ArrayList<>(new java.util.LinkedHashSet<>(errors)));
            out = d.put("subject", subject).put("body", body);
        }
        return out;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        require();
        if ("issue".equals(action)) {
            core.audit(by.username(), "HRLETTER_ISSUED", HcmW3Types.HRLETTER, d.number(), Data.str(d.data(), "employee") + " " + Data.str(d.data(), "template"));
            return d.put("issuedOn", core.today().toString()).put("issuedBy", by.username());
        }
        return d;
    }
}
