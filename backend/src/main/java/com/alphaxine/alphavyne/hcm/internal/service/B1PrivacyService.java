package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.api.HcmB1Permissions;
import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Wave B2 (non-statutory): HCM-013 bank accounts, 115 data subject requests, 116 consent, 118 grievances, 061 background checks, 063/065 forms, 101/102 travel, 088 incentives, 098 benefits. */
@Service
public class B1PrivacyService implements KindService {
    private static final Set<String> OWN = Set.of(EMPBANK, CONSENT, DSAR, GRIEVANCE, BGV, FORMSUB, TRAVELREQ, INCENTIVE, BENEFITENROL);
    private final HcmCore core;
    private final ScopeService scope;

    public B1PrivacyService(HcmCore core, ScopeService scope) { this.core = core; this.scope = scope; }

    private com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCipher(com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher) { this.cipher = cipher; }

    public B1PrivacyService withCipher(com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher) { this.cipher = cipher; return this; }

    @Override public Set<String> kinds() { return OWN; }

    private boolean self(Principal by, String employee) { return scope.isSelf(by, employee); }

    private void selfOrHr(Principal by, String employee, String what) { if (!core.isAll(by) && !self(by, employee)) throw new PlatformException.Forbidden("You can " + what + " for yourself; HR for anyone."); }

    private void decide(Doc d, Principal by) {
        String emp = Data.str(d.data(), "employee");
        if (self(by, emp)) throw new PlatformException.Forbidden("You cannot decide your own request.");
        if (!core.isAll(by) && !core.teamFor(by, "hcm." + d.kind()).contains(emp)) throw new PlatformException.Forbidden("You decide only for your own team.");
    }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        B1Gate.require(core, d.kind());
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        return switch (d.kind()) {
            case EMPBANK -> bankSave(d, emp, by, creating);
            case CONSENT -> { selfOrHr(by, emp.number(), "give consent"); refOk(R_CONSENT_PURPOSE, Data.str(d.data(), "purpose")); yield d; }
            case DSAR -> dsarSave(d, creating);
            case GRIEVANCE -> grievanceSave(d, emp, by, creating);
            case BGV -> bgvSave(d, emp);
            case FORMSUB -> formSave(d, emp, by, creating);
            case TRAVELREQ -> travelSave(d, emp, by, creating);
            case INCENTIVE -> incentiveSave(d);
            default -> benefitSave(d, emp, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        B1Gate.require(core, d.kind());
        String emp = Data.str(d.data(), "employee");
        switch (d.kind()) {
            case EMPBANK -> selfOrHr(by, emp, "change bank details");
            case CONSENT -> { selfOrHr(by, emp, "withdraw consent"); return d.put("withdrawnOn", core.today().toString()); }
            case DSAR -> core.audit(by.username(), "DSAR_" + action.toUpperCase(), DSAR, d.number(), emp);
            case GRIEVANCE -> { return grievanceAct(d, action, p, by); }
            case TRAVELREQ -> { if ("approve".equals(action) || "reject".equals(action)) decide(d, by); else selfOrHr(by, emp, "change a request"); }
            case INCENTIVE -> { decide(d, by); }
            case BENEFITENROL -> selfOrHr(by, emp, "end an enrolment");
            case FORMSUB -> { if (self(by, emp)) throw new PlatformException.Forbidden("You cannot review your own submission."); }
            default -> { }
        }
        return d;
    }

    private void refOk(String kind, String code) { if (code != null && core.ref(kind, code).isEmpty()) throw new PlatformException.Invalid(kind + " " + code + " does not exist."); }

    // bank (HCM-013)
    private Doc bankSave(Doc d, Doc emp, Principal by, boolean creating) {
        selfOrHr(by, emp.number(), "enter bank details");
        String acc = Data.str(d.data(), "accountNumber").replaceAll("\\s", "");
        if (acc.contains("*")) { if (!creating) return d.withData(withKeep(d, acc)); throw new PlatformException.Invalid("Enter the whole account number."); }
        if (!acc.matches("[A-Za-z0-9]{4,34}")) throw new PlatformException.Invalid("The account number must be 4 to 34 letters or digits.");
        if (Boolean.TRUE.equals(d.data().get("primary"))) for (Doc o : core.byField(EMPBANK, "employee", emp.number()))
            if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status()) && Boolean.TRUE.equals(o.data().get("primary"))) throw new PlatformException.Conflict("There is already a primary account (" + o.number() + "); archive it first.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (core.config().bool(com.alphaxine.alphavyne.hcm.internal.config.HcmW2Config.BANK_ENCRYPT, null)) {
            if (cipher == null) throw new PlatformException.Conflict("Bank account encryption is switched on but no field cipher is available; the account was not saved.");
            acc = cipher.encrypt(ScopeService.BANK_CONTEXT, acc);   // fails closed when the key is missing
        }
        m.put("accountNumber", acc);
        core.audit(by.username(), creating ? "BANK_ENTERED" : "BANK_CHANGED", EMPBANK, d.number(), emp.number());   // who, never the number
        return d.withData(m);
    }

    /** A masked value came back in an edit: keep the stored number. */
    private Map<String, Object> withKeep(Doc d, String masked) {
        Doc stored = core.store().find(EMPBANK, d.number()).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("accountNumber", Data.str(stored.data(), "accountNumber"));
        return m;
    }

    // DSAR (HCM-115)
    private Doc dsarSave(Doc d, boolean creating) {
        if (!creating) return d;
        long days = core.config().number(HcmB1Config.DSAR_DAYS, null);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (days > 0) m.put("dueOn", LocalDate.parse(Data.str(d.data(), "receivedOn")).plusDays(days).toString());
        return d.withData(m);
    }

    public List<Map<String, Object>> dsarOverdue() {
        List<Map<String, Object>> out = new ArrayList<>();
        String today = core.today().toString();
        for (Doc d : core.all(DSAR)) if (List.of("RECEIVED", "IN_PROGRESS").contains(d.status()) && Data.str(d.data(), "dueOn") != null && Data.str(d.data(), "dueOn").compareTo(today) < 0)
            out.add(Data.mapOf("request", d.number(), "requestType", Data.str(d.data(), "requestType"), "dueOn", Data.str(d.data(), "dueOn")));
        return out;
    }

    // grievance (HCM-118): visible to the complainant and holders of hcm.grievance.manage only (see ScopeService)
    private Doc grievanceSave(Doc d, Doc emp, Principal by, boolean creating) {
        if (creating) {
            selfOrHr(by, emp.number(), "raise a grievance");
            long days = core.config().number(HcmB1Config.GRIEVANCE_DAYS, null);
            if (days > 0) return d.put("dueDate", core.today().plusDays(days).toString());
        }
        return d;
    }

    private Doc grievanceAct(Doc d, String action, Map<String, Object> p, Principal by) {
        String complainant = Data.str(d.data(), "employee");
        if ("investigate".equals(action)) {
            String inv = Data.str(p, "investigator");
            if (inv.equals(complainant)) throw new PlatformException.Invalid("The investigator cannot be the complainant.");
            core.activeEmployee(inv);
            core.audit(by.username(), "GRIEVANCE_INVESTIGATION_STARTED", GRIEVANCE, d.number(), inv);
            return d.put("investigator", inv);
        }
        if (self(by, complainant)) throw new PlatformException.Forbidden("You cannot close your own grievance.");
        core.audit(by.username(), "GRIEVANCE_CLOSED", GRIEVANCE, d.number(), "");
        return d.put("outcome", Data.str(p, "outcome"));
    }

    // background check (HCM-061)
    private Doc bgvSave(Doc d, Doc emp) {
        refOk(R_BGV_CHECK, Data.str(d.data(), "checkType"));
        Doc c = core.store().find(CONSENT, Data.str(d.data(), "consent")).orElseThrow(() -> new PlatformException.Invalid("The consent record does not exist."));
        if (!"GIVEN".equals(c.status()) || !emp.number().equals(Data.str(c.data(), "employee"))) throw new PlatformException.Conflict("A background check needs a consent of this person that has not been withdrawn.");
        return d;
    }

    // forms (HCM-063, 065)
    private Doc formSave(Doc d, Doc emp, Principal by, boolean creating) {
        selfOrHr(by, emp.number(), "submit a form");
        Doc def = core.ref(R_FORM_DEF, Data.str(d.data(), "form")).orElseThrow(() -> new PlatformException.Invalid("The form does not exist."));
        Map<String, String> answers = new LinkedHashMap<>();
        for (String line : Data.str(d.data(), "answers").split("\\R")) { int i = line.indexOf('='); if (i > 0) answers.put(line.substring(0, i).trim(), line.substring(i + 1).trim()); }
        List<String> errors = new ArrayList<>();
        for (String line : Data.str(def.data(), "fields").split("\\R")) {
            String[] f = line.split("\\|");
            if (f.length < 3 || f[0].isBlank()) continue;
            String key = f[0].trim(), type = f[2].trim().toUpperCase(), v = answers.get(key);
            boolean req = f.length > 3 && f[3].trim().equalsIgnoreCase("Y");
            if (v == null || v.isEmpty()) { if (req) errors.add(f[1].trim() + " is required."); continue; }
            try {
                switch (type) { case "NUMBER" -> new java.math.BigDecimal(v); case "DATE" -> LocalDate.parse(v); case "YESNO" -> { if (!v.equals("Y") && !v.equals("N")) throw new IllegalArgumentException(); } default -> { } }
            } catch (RuntimeException e) { errors.add(f[1].trim() + " is not a valid " + type.toLowerCase() + "."); }
        }
        if (Data.bool(def.data(), "signature")) {
            String sig = Data.str(d.data(), "signedName");
            if (sig == null || !sig.trim().equalsIgnoreCase(String.valueOf(Data.str(emp.data(), "name")).replace(" (demo)", "").trim()) && !sig.trim().equalsIgnoreCase(String.valueOf(Data.str(emp.data(), "name")).trim())) errors.add("Type your full name as it is on your employee record to sign.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return Data.str(d.data(), "signedName") == null ? d : d.put("signedOn", core.today().toString());
    }

    // travel (HCM-101, 102)
    private Doc travelSave(Doc d, Doc emp, Principal by, boolean creating) {
        selfOrHr(by, emp.number(), "request travel");
        LocalDate from = LocalDate.parse(Data.str(d.data(), "departDate")), to = LocalDate.parse(Data.str(d.data(), "returnDate"));
        if (to.isBefore(from)) throw new PlatformException.Invalid("The return is before the departure.");
        long est = Data.lng(d.data(), "estimateMinor");
        if (est < 0) throw new PlatformException.Invalid("The estimate cannot be negative.");
        String pol = Data.str(d.data(), "policy");
        if (pol != null) {
            Doc p = core.ref(R_TRAVEL_POLICY, pol).orElseThrow(() -> new PlatformException.Invalid("Travel policy " + pol + " does not exist."));
            if (p.data().get("maxPerDayMinor") != null) {
                long days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1, cap = Data.lng(p.data(), "maxPerDayMinor") * days;
                if (est > cap && Data.str(d.data(), "exception") == null) throw new PlatformException.Invalid("The estimate " + est + " is above the policy limit " + cap + "; give a reason in the exception field.");
            }
        }
        return d;
    }

    // incentives (HCM-088)
    private Doc incentiveSave(Doc d) {
        Doc plan = core.ref(R_INCENTIVE_PLAN, Data.str(d.data(), "plan")).orElseThrow(() -> new PlatformException.Invalid("Incentive plan does not exist."));
        long target = Data.lng(d.data(), "targetMinor"), pct = Data.lng(d.data(), "achievementPct");
        if (target < 0 || pct < 0) throw new PlatformException.Invalid("Target and achievement cannot be negative.");
        if (plan.data().get("capPct") != null) pct = Math.min(pct, Data.lng(plan.data(), "capPct"));
        long payout = BigInteger.valueOf(target).multiply(BigInteger.valueOf(pct)).divide(BigInteger.valueOf(100)).longValueExact();
        return d.put("payoutMinor", payout);
    }

    // benefits (HCM-098)
    private Doc benefitSave(Doc d, Doc emp, Principal by, boolean creating) {
        selfOrHr(by, emp.number(), "enrol");
        Doc plan = core.ref(R_BENEFIT_PLAN, Data.str(d.data(), "plan")).orElseThrow(() -> new PlatformException.Invalid("Benefit plan does not exist."));
        if (!creating) return d;
        LocalDate today = core.today();
        if (Data.str(plan.data(), "windowFrom") != null && today.isBefore(LocalDate.parse(Data.str(plan.data(), "windowFrom"))) || Data.str(plan.data(), "windowTo") != null && today.isAfter(LocalDate.parse(Data.str(plan.data(), "windowTo")))) throw new PlatformException.Conflict("Enrolment for this plan is not open today.");
        String grades = Data.str(plan.data(), "eligibleGrades");
        if (grades != null && !HcmCore.csv(grades).contains(Data.str(emp.data(), "grade"))) throw new PlatformException.Conflict("The employee's grade is not eligible for this plan.");
        List<String> deps = HcmCore.csv(Data.str(d.data(), "dependants"));
        if (plan.data().get("maxDependants") != null && deps.size() > Data.lng(plan.data(), "maxDependants")) throw new PlatformException.Invalid("This plan covers " + Data.lng(plan.data(), "maxDependants") + " dependant(s) at most.");
        for (String n : deps) { Doc dep = core.store().find(DEPENDANT, n).orElseThrow(() -> new PlatformException.Invalid("Dependant " + n + " does not exist.")); if (!emp.number().equals(Data.str(dep.data(), "employee"))) throw new PlatformException.Invalid("Dependant " + n + " belongs to someone else."); }
        for (Doc o : core.byField(BENEFITENROL, "employee", emp.number())) if ("ENROLLED".equals(o.status()) && Data.str(d.data(), "plan").equals(Data.str(o.data(), "plan"))) throw new PlatformException.Conflict("Already enrolled in this plan (" + o.number() + ").");
        return d;
    }
}
