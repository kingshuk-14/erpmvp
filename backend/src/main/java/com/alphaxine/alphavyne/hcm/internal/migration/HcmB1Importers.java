package com.alphaxine.alphavyne.hcm.internal.migration;

import com.alphaxine.alphavyne.hcm.internal.service.B1OrgService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Wave B1 importers of the HCM gap rows: employee data updates (HCM-020), attendance (HCM-050), organisation units (HCM-026) and issued assets (HCM-125). Each goes through the same service or document engine as the screens, so every rule holds. */
public final class HcmB1Importers {
    private HcmB1Importers() {}

    public static final String EMPLOYEE_UPDATE = "hcm.employeeupdate.import", ATTENDANCE_IMPORT = "hcm.attendance.import", ORGUNIT_IMPORT = "hcm.orgunit.import", EMPASSET_IMPORT = "hcm.empasset.import";

    /** Employee data updates in bulk (HCM-020): one row per employee with the columns to change; same dry run and rules as the mass-change service. */
    @Component
    public static class EmployeeUpdate implements ImportHandler {
        private final B1OrgService org;

        public EmployeeUpdate(B1OrgService org) { this.org = org; }

        @Override public String code() { return "EMPLOYEE_UPDATE"; }
        @Override public String module() { return "hcm"; }
        @Override public String title() { return "Employee data update"; }
        @Override public String description() { return "Changes position, grade, cost centre, manager, organisation unit, job code, department, work schedule or notice days of existing employees, with the rules of the screens. Needs hcm.masschange.enabled. A blank cell leaves the value as it is. The effective date column schedules the change when effective dating is on."; }
        @Override public int order() { return 96; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("employee", "Employee", "Employee number", "E-0001"), ImportColumn.opt("effectiveDate", "Effective date", "Blank = today", "2027-01-01"), ImportColumn.opt("positionCode", "Position", "Position number", "POS-0001"), ImportColumn.opt("position", "Position title", "", "Consultant"),
                    ImportColumn.opt("grade", "Grade", "", "G2"), ImportColumn.opt("costCentre", "Cost centre", "", "CC-100"), ImportColumn.opt("manager", "Manager", "Employee number", "E-0002"), ImportColumn.opt("orgUnit", "Organisation unit", "OU number", "OU-0001"),
                    ImportColumn.opt("jobCode", "Job code", "", "CONSULTANT"), ImportColumn.opt("department", "Department", "", "Delivery"), ImportColumn.opt("workSchedule", "Work schedule", "", "SAT13"), ImportColumn.opt("noticeDays", "Notice days", "", "60"));
        }
        @Override public List<String> keyColumns() { return List.of("employee"); }
        @Override public String permission() { return EMPLOYEE_UPDATE; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }

        private Map<String, Object> run(ImportContext cx, List<ImportRow> rows, boolean dry, String effective) {
            List<Map<String, Object>> in = new ArrayList<>();
            for (ImportRow r : rows) { Map<String, Object> m = new LinkedHashMap<>(); for (ImportColumn c : columns()) if (!"effectiveDate".equals(c.name()) && r.opt(c.name()) != null) m.put(c.name(), r.opt(c.name())); in.add(m); }
            return org.massChange(in, effective, dry, cx.user());
        }

        private static String effective(List<ImportRow> rows) {
            String e = null;
            for (ImportRow r : rows) { String v = r.opt("effectiveDate"); if (v != null && e != null && !e.equals(v)) throw new IllegalArgumentException("One file has one effective date."); if (v != null) e = v; }
            return e;
        }

        @SuppressWarnings("unchecked")
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            Map<String, Object> res;
            try { res = run(cx, rows, true, effective(rows)); } catch (RuntimeException e) { rows.forEach(r -> r.error(String.valueOf(e.getMessage()))); return; }
            List<Map<String, Object>> per = (List<Map<String, Object>>) res.get("rows");
            for (int i = 0; i < rows.size() && i < per.size(); i++) if ("ERROR".equals(per.get(i).get("status"))) rows.get(i).error(String.valueOf(per.get(i).get("message")));
        }

        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            run(cx, rows, false, effective(rows));
            for (ImportRow r : rows) r.ref(r.get("employee"));
        }

        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { throw new UnsupportedOperationException("Employee updates are corrected with a new update; the job history keeps both."); }
    }

    /** Shared shape of the document importers. */
    abstract static class DocImporter implements ImportHandler {
        final DocEngine engine;
        DocImporter(DocEngine engine) { this.engine = engine; }
        abstract String kind();
        abstract Map<String, Object> header(ImportContext cx, ImportRow r);
        @Override public String module() { return "hcm"; }
        @Override public List<String> keyColumns() { return List.of(); }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("hcm", kind(), header(cx, r), List.of(), cx.user()).forEach(r::error); } catch (RuntimeException e) { r.error(String.valueOf(e.getMessage())); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { Doc d = engine.create("hcm", kind(), header(cx, r), List.of(), cx.user()); r.ref(d.number()); }
        }
        String emp(ImportContext cx, ImportRow r) { return cx.resolve("EMPLOYEE", r.get("employee")).orElse(r.get("employee")); }
    }

    @Component
    public static class Attendance extends DocImporter {
        public Attendance(DocEngine engine) { super(engine); }
        @Override String kind() { return com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.ATTENDANCE; }
        @Override public String code() { return "ATTENDANCE"; }
        @Override public String title() { return "Attendance records"; }
        @Override public String description() { return "One row per employee and day from a clock or biometric export: mode OFFICE, WFH, ON_DUTY or CLIENT_SITE, optional clock-in and clock-out as HH:mm. Needs hcm.attendance.enabled. The late mark follows hcm.attendance.late_after."; }
        @Override public int order() { return 97; }
        @Override public List<ImportColumn> columns() { return List.of(ImportColumn.req("employee", "Employee", "Employee number", "E-0001"), ImportColumn.req("date", "Date", "YYYY-MM-DD", "2026-12-01"), ImportColumn.req("mode", "Where", "OFFICE, WFH, ON_DUTY, CLIENT_SITE", "OFFICE"), ImportColumn.opt("clockIn", "Clock in", "HH:mm", "09:05"), ImportColumn.opt("clockOut", "Clock out", "HH:mm", "18:00")); }
        @Override public List<String> keyColumns() { return List.of("employee", "date"); }
        @Override public String permission() { return ATTENDANCE_IMPORT; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("employee", emp(cx, r)); h.put("date", r.get("date")); h.put("mode", r.get("mode").toUpperCase(java.util.Locale.ROOT)); h.put("source", "IMPORT");
            if (r.opt("clockIn") != null) h.put("clockIn", r.get("clockIn")); if (r.opt("clockOut") != null) h.put("clockOut", r.get("clockOut"));
            return h;
        }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { throw new UnsupportedOperationException("Attendance records are corrected with a regularisation request."); }
    }

    @Component
    public static class OrgUnit extends DocImporter {
        public OrgUnit(DocEngine engine) { super(engine); }
        @Override String kind() { return com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.ORGUNIT; }
        @Override public String code() { return "ORGUNIT"; }
        @Override public String title() { return "Organisation units"; }
        @Override public String description() { return "Divisions, practices, departments and teams with the unit they belong to (the parent must appear earlier in the file or already exist, by number). Needs hcm.orgunit.enabled."; }
        @Override public int order() { return 94; }
        @Override public List<ImportColumn> columns() { return List.of(ImportColumn.req("name", "Name", "", "Delivery"), ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.req("unitType", "Level", "DIVISION, PRACTICE, DEPARTMENT, TEAM, OTHER", "DIVISION"), ImportColumn.opt("parent", "Parent unit", "OU number or the legacy key of an earlier row", ""), ImportColumn.opt("head", "Head", "Employee number", "")); }
        @Override public List<String> keyColumns() { return List.of("name", "companyCode"); }
        @Override public String permission() { return ORGUNIT_IMPORT; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("name", r.get("name")); h.put("companyCode", r.get("companyCode")); h.put("unitType", r.get("unitType").toUpperCase(java.util.Locale.ROOT));
            if (r.opt("parent") != null) h.put("parent", cx.resolve("ORGUNIT", r.get("parent")).orElse(r.get("parent")));
            if (r.opt("head") != null) h.put("head", r.get("head"));
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) { if (r.opt("parent") != null && !r.get("parent").startsWith("OU-")) continue; try { engine.check("hcm", kind(), header(cx, r), List.of(), cx.user()).forEach(r::error); } catch (RuntimeException e) { r.error(String.valueOf(e.getMessage())); } } }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { for (int i = rows.size() - 1; i >= 0; i--) if (rows.get(i).ref() != null) engine.transition("hcm", kind(), rows.get(i).ref(), "deactivate", Map.of("reason", "Rolled back with data migration batch " + cx.batchId()), cx.user()); }
    }

    @Component
    public static class Asset extends DocImporter {
        public Asset(DocEngine engine) { super(engine); }
        @Override String kind() { return com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.EMPASSET; }
        @Override public String code() { return "EMPASSET"; }
        @Override public String title() { return "Issued assets"; }
        @Override public String description() { return "Assets currently held by employees (asset type code, description, serial number, issue date). Needs hcm.assets.enabled and the asset types."; }
        @Override public int order() { return 98; }
        @Override public List<ImportColumn> columns() { return List.of(ImportColumn.req("employee", "Employee", "Employee number", "E-0001"), ImportColumn.req("assetType", "Asset type", "Code", "LAPTOP"), ImportColumn.req("description", "Description", "", "Laptop"), ImportColumn.opt("serialNo", "Serial number", "", "SN-1"), ImportColumn.req("issuedOn", "Issued on", "YYYY-MM-DD", "2026-06-01")); }
        @Override public List<String> keyColumns() { return List.of("employee", "assetType", "serialNo"); }
        @Override public String permission() { return EMPASSET_IMPORT; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("employee", emp(cx, r)); h.put("assetType", r.get("assetType")); h.put("description", r.get("description")); h.put("issuedOn", r.get("issuedOn"));
            if (r.opt("serialNo") != null) h.put("serialNo", r.get("serialNo"));
            return h;
        }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { for (CommittedRow r : rows) if (r.ref() != null) engine.transition("hcm", kind(), r.ref(), "lost", Map.of("reason", "Rolled back with data migration batch " + cx.batchId()), cx.user()); }
    }

}
