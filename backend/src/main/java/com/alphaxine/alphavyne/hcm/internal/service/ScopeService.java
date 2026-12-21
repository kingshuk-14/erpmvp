package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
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
    private static final Set<String> TEAM_KINDS = Set.of(LEAVE, TIMESHEET, REVIEW, CASSESS, IDP, ENROLMENT, EMPDOC, JOBHISTORY, ONBOARDING, CPLAN, LEAVE_ADJUSTMENT, RESIGNATION, EMPSKILL, EMPCHANGE, ASSIGNMENT, ATTENDANCE, ATTREG, COMPOFF, EMPASSET, POLICYACK, TRAVELREQ, TRAINREQ, LEARNPLAN, PIP, PROJFEEDBACK);
    private static final Set<String> PRIVATE_KINDS = Set.of(SALARY, EQUITY, GLOBALASSIGN, EQEVENT, EMPCONTACT, DEPENDANT, EMPBANK, CONSENT, DSAR, BGV, FORMSUB, INCENTIVE, BENEFITENROL, com.alphaxine.alphavyne.hcm.api.HcmW3Types.HRLETTER);
    private final HcmCore core;

    public ScopeService(HcmCore core) { this.core = core; }

    private com.alphaxine.alphavyne.platform.privacy.api.ReadAccessLog readLog;

    /** HCM-025: a bank record shown unmasked is written to the read log (does nothing while privacy.readlog.enabled is off). Optional collaborator, set by Spring. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReadLog(com.alphaxine.alphavyne.platform.privacy.api.ReadAccessLog readLog) { this.readLog = readLog; }

    /** HCM-025: a custom read of personal or pay data (report, export) is written to the read log. Does nothing while privacy.readlog.enabled is off; never throws. */
    public void logRead(String kind, String number, String dataClass, String via, Principal by) {
        if (readLog == null) return;
        try { readLog.record("hcm", kind, number, dataClass, via, by); } catch (RuntimeException ignored) { /* the log never breaks the read */ }
    }

    private com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher;

    /** Optional collaborator (PLATFORM-125): decrypts encrypted bank account numbers on read. Values that are not encrypted pass through, so old data stays readable (dual read). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCipher(com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher) { this.cipher = cipher; }

    public ScopeService withCipher(com.alphaxine.alphavyne.platform.secrets.api.FieldCipher cipher) { this.cipher = cipher; return this; }

    public static final String BANK_CONTEXT = "hcm.EMPBANK.accountNumber";

    /** The account number in clear. Fails closed (a PlatformException) when the value is encrypted and cannot be decrypted. */
    public String plainAccount(String stored) {
        if (stored == null || cipher == null || !cipher.isEncrypted(stored)) return stored;
        return cipher.decrypt(BANK_CONTEXT, stored);
    }

    /** Encrypts a plain account number, or moves an encrypted one to the active key (key rotation). */
    public String rotateAccount(String stored) {
        if (cipher == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict("No field cipher is available.");
        return cipher.rotate(BANK_CONTEXT, stored);
    }

    /** Test hook and wiring: the same as the setter. */
    public ScopeService withReadLog(com.alphaxine.alphavyne.platform.privacy.api.ReadAccessLog readLog) { this.readLog = readLog; return this; }

    public boolean canSeeEmployee(Principal by, String employee) {
        if (core.isAll(by)) return true;
        if (core.partnerSees(by, employee)) return true;   // HCM-024: HR partner scope (switch hcm.scope.partner_enabled)
        Optional<Doc> me = core.employeeOf(by);
        return me.isPresent() && (me.get().number().equals(employee) || core.teamFor(by, "hcm.LEAVE", "hcm.TIMESHEET").contains(employee) || core.matrixTeam(me.get().number()).contains(employee));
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
        if (k.equals(REPORTLINE)) return core.isAll(by) || canSeeEmployee(by, Data.str(d.data(), "employee")) || isSelf(by, Data.str(d.data(), "manager"));
        if (k.equals(EXITINT)) return core.isAll(by) || isSelf(by, Data.str(d.data(), "interviewer"));   // exit feedback: HR and the interviewer only
        if (k.equals(HRCASE)) return core.isAll(by) || isSelf(by, Data.str(d.data(), "employee")) || isSelf(by, Data.str(d.data(), "handler")) || (!Data.bool(d.data(), "confidential") && by.has("hcm.hrcase.handle"));
        if (k.equals(ANNOUNCEMENT)) return "PUBLISHED".equals(d.status()) || by.has("hcm.announcement.publish");
        if (k.equals(FB360RESP)) return isSelf(by, Data.str(d.data(), "rater"));   // answers are anonymous: only the rater sees their own, results come aggregated
        if (k.equals(FB360)) return core.isAll(by) || HcmCore.csv(Data.str(d.data(), "raters")).contains(core.employeeOf(by).map(Doc::number).orElse("-"));
        if (k.equals(REFERRAL)) return core.isAll(by) || isSelf(by, Data.str(d.data(), "referrer")) || by.has("hcm.referral.manage");
        if (k.equals(MENTORSHIP)) return core.isAll(by) || isSelf(by, Data.str(d.data(), "mentor")) || isSelf(by, Data.str(d.data(), "mentee")) || by.has("hcm.mentorship.manage");
        if (k.equals(GRIEVANCE)) return by.has("hcm.grievance.manage") || isSelf(by, Data.str(d.data(), "employee")) || isSelf(by, Data.str(d.data(), "investigator"));   // not even general HR: complainant, investigator and grievance managers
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

    /** The bank record as the viewer may see it: the account number masked to its last four characters unless the viewer holds hcm.empbank.reveal. */
    Doc maskBank(Principal by, Doc d) {
        String raw = Data.str(d.data(), "accountNumber");
        if (by.has("hcm.empbank.reveal")) {
            if (readLog != null) readLog.record("hcm", EMPBANK, d.number(), "BANK", "hcm.empbank.reveal", by);
            if (raw == null || cipher == null || !cipher.isEncrypted(raw)) return d;
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("accountNumber", plainAccount(raw));
            return d.withData(m);
        }
        if (raw == null) return d;
        String acc;
        try { acc = plainAccount(raw); } catch (RuntimeException e) { acc = "????"; }   // cannot decrypt: show nothing of it
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("accountNumber", "*".repeat(Math.max(0, acc.length() - 4)) + acc.substring(Math.max(0, acc.length() - 4)));
        return d.withData(m);
    }

    /** The document as the viewer may see it: self-declared gender is shown only to holders of the diversity permission. */
    public Doc redact(Principal by, Doc d) {
        if (EMPBANK.equals(d.kind())) d = maskBank(by, d);   // HCM-013: account number masked unless hcm.empbank.reveal
        if (EMPLOYEE.equals(d.kind()) && !core.isAll(by) && !isSelf(by, d.number())) d = CountryData.redact(core, d);   // confidential country-specific fields: HR and the person only
        if (EMPLOYEE.equals(d.kind()) && !isSelf(by, d.number())) { String num = d.number(); d = B1Custom.redact(core, d, by, !core.isAll(by) && core.employeeOf(by).map(me -> core.teamOf(me.number()).contains(num)).orElse(false)); }   // custom fields by their read level, date of birth: HR and the person only
        if (EMPLOYEE.equals(d.kind()) && d.data().containsKey("gender") && !by.has("hcm.diversity.read") && !isSelf(by, d.number())) {
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.remove("gender");
            return d.withData(m);
        }
        return d;
    }
}
