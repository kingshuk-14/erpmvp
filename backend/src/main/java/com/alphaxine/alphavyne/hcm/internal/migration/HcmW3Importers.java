package com.alphaxine.alphavyne.hcm.internal.migration;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Gap wave 3 importers (PLATFORM-075): candidates (no consent flag is imported: consent must be given by the person, A-2282) and employee skills. Both go through the document engine, like the screens. */
public final class HcmW3Importers {
    private HcmW3Importers() {}

    public static final String CANDIDATE_IMPORT = "hcm.candidate.import", EMPSKILL_IMPORT = "hcm.empskill.import";

    abstract static class Base implements ImportHandler {
        final DocEngine engine;
        Base(DocEngine engine) { this.engine = engine; }
        abstract String kind();
        abstract Map<String, Object> header(ImportContext cx, ImportRow r);
        @Override public String module() { return "hcm"; }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("hcm", kind(), header(cx, r), List.of(), cx.user()).forEach(r::error); } catch (RuntimeException e) { r.error(String.valueOf(e.getMessage())); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { Doc d = engine.create("hcm", kind(), header(cx, r), List.of(), cx.user()); r.ref(d.number()); }
        }
    }

    @Component
    public static class Candidate extends Base {
        public Candidate(DocEngine engine) { super(engine); }
        @Override String kind() { return HcmDocTypes.CANDIDATE; }
        @Override public String code() { return "CANDIDATE"; }
        @Override public String title() { return "Candidates"; }
        @Override public String description() { return "Candidates and talent-pool members from a previous system: name, e-mail, phone, source (REFERRAL, CAREER_SITE, JOB_BOARD, SOCIAL, AGENCY, CAMPUS, OTHER), pool, current employer. Consent to career news is never imported; the person gives it again. Duplicate rules of hcm.candidate.duplicate_mode apply."; }
        @Override public int order() { return 99; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("name", "Name", "", "A. Candidate"), ImportColumn.req("email", "E-mail", "", "a.candidate@example.invalid"), ImportColumn.opt("phone", "Phone", "", "+91 90000 00000"), ImportColumn.req("source", "Source", "REFERRAL, CAREER_SITE, JOB_BOARD, SOCIAL, AGENCY, CAMPUS or OTHER", "OTHER"),
                    ImportColumn.opt("pool", "Talent pool", "Code", "ENG"), ImportColumn.opt("currentEmployer", "Current employer", "", ""));
        }
        @Override public List<String> keyColumns() { return List.of("email"); }
        @Override public String permission() { return CANDIDATE_IMPORT; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("name", r.get("name")); h.put("email", r.get("email")); h.put("source", r.get("source").toUpperCase(Locale.ROOT));
            for (String k : new String[] {"phone", "pool", "currentEmployer"}) if (r.opt(k) != null) h.put(k, r.get(k));
            return h;
        }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { for (CommittedRow r : rows) if (r.ref() != null) engine.transition("hcm", kind(), r.ref(), "withdraw", Map.of(), cx.user()); }
    }

    @Component
    public static class EmployeeSkill extends Base {
        public EmployeeSkill(DocEngine engine) { super(engine); }
        @Override String kind() { return HcmDocTypes.EMPSKILL; }
        @Override public String code() { return "EMPSKILL"; }
        @Override public String title() { return "Employee skills"; }
        @Override public String description() { return "Skills of employees: employee number, skill code (must exist), level 1 to 5, source, optional years, certification and expiry."; }
        @Override public int order() { return 100; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("employee", "Employee", "Employee number", "E-0001"), ImportColumn.req("skill", "Skill", "Code", "JAVA"), ImportColumn.req("level", "Level", "1 to 5", "3"), ImportColumn.req("source", "Source", "SELF, MANAGER, CERTIFICATE or ASSESSED", "MANAGER"),
                    ImportColumn.opt("yearsExperience", "Years", "", "4"), ImportColumn.opt("certification", "Certification", "", ""), ImportColumn.opt("certExpiry", "Valid until", "YYYY-MM-DD", ""));
        }
        @Override public List<String> keyColumns() { return List.of("employee", "skill"); }
        @Override public String permission() { return EMPSKILL_IMPORT; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("employee", cx.resolve("EMPLOYEE", r.get("employee")).orElse(r.get("employee"))); h.put("skill", r.get("skill"));
            try { h.put("level", Long.parseLong(r.get("level").trim())); } catch (NumberFormatException e) { r.error("Level must be a whole number from 1 to 5."); }
            h.put("source", r.get("source").toUpperCase(Locale.ROOT));
            for (String k : new String[] {"yearsExperience", "certification", "certExpiry"}) if (r.opt(k) != null) h.put(k, r.get(k));
            return h;
        }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { for (CommittedRow r : rows) if (r.ref() != null) engine.transition("hcm", kind(), r.ref(), "archive", Map.of(), cx.user()); }
    }
}
