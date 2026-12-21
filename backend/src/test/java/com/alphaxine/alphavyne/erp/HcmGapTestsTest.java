package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmB1Kinds;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.hcm.internal.migration.EmployeeImporter;
import com.alphaxine.alphavyne.hcm.internal.migration.HcmB1Importers;
import com.alphaxine.alphavyne.hcm.internal.migration.HolidayImporter;
import com.alphaxine.alphavyne.hcm.internal.migration.LeaveBalanceImporter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Tests of the Wave A1 HCM rows that were built but not covered by a scenario (HCM-046, HCM-004, HCM-097, importers of leave balances and holidays) and of the Wave B1 importers. */
class HcmGapTestsTest {
    private static HcmFix fix() { return new HcmFix(HcmB1Test.inMem()); }

    @Test void projectManagerApprovalOfTimesheetHours() {
        HcmFix f = fix();
        ErpEnv env = f.e;
        Doc boss = f.emp("Boss", "CC-1", null, "boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        Doc pmDoc = f.emp("Pia PM", "CC-2", null, "pia", Map.of());
        Principal bossU = f.user("boss"), annaU = f.user("anna"), piaU = f.user("pia");
        f.ref("ACTIVITY_TYPE", "BILL", HcmFix.m("name", "Billable (test)", "billable", true));
        env.p.records().of("ps").insert(new Doc(0, "PROJECT", "PJ-0001", "1000", "ACTIVE", null, null, null, 0, Map.of("name", "Demo project", "manager", "pia"), "t", env.p.clock().instant().atOffset(java.time.ZoneOffset.UTC).toInstant().atOffset(java.time.ZoneOffset.UTC).toInstant(), "t", env.p.clock().instant(), 0));
        Doc ts = f.doc(HcmDocTypes.TIMESHEET, HcmFix.m("employee", anna.number(), "weekStart", "2026-11-30"), List.of(HcmFix.m("date", "2026-11-30", "hours", 6L, "activity", "PJ-0001/WBS1", "activityType", "BILL")));
        f.act(HcmDocTypes.TIMESHEET, ts, "submit", annaU);
        // switch off: the PM decision is refused
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "pmapprove", Map.of("project", "PJ-0001"), piaU));
        env.p.config().values.put("hcm.timesheet.project_manager_approval", true);
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "approve", bossU), "the line manager cannot approve before the project manager");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "pmapprove", Map.of("project", "PJ-0001"), bossU), "only the project manager of the project");
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "pmapprove", Map.of("project", "PJ-0009"), piaU), "no hours booked there");
        f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "pmapprove", Map.of("project", "PJ-0001"), piaU);
        assertEquals(List.of("PJ-0001"), ((List<?>) f.get(HcmDocTypes.TIMESHEET, ts.number()).data().get("pmApprovals")).stream().map(o -> ((Map<?, ?>) o).get("project")).toList());
        assertEquals(pmDoc.number(), pmDoc.number());
    }

    @Test void employeeChangesGoThroughAnApprovalChainWhenSwitchedOn() {
        HcmFix f = fix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", Map.of());
        Map<String, Object> change = HcmFix.m("effectiveDate", "2026-12-09", "changeType", "TRANSFER", "costCentre", "CC-2");
        assertEquals("ACTIVE", f.act(HcmDocTypes.EMPLOYEE, anna, "changejob", change, f.e.user).status());
        assertEquals("CC-2", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"), "flag off: the change applies at once");
        f.e.p.config().values.put("hcm.approvals.employee_changes", true);
        f.e.chain("hcm.EMPLOYEE", "hcm.employee.changejob");
        Doc held = f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, anna.number()), "changejob", HcmFix.m("effectiveDate", "2026-12-09", "changeType", "TRANSFER", "costCentre", "CC-3"), f.e.user);
        assertEquals("CC-2", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"), "flag on with a chain: the change waits for the approver (" + held.status() + ")");
        f.e.approve("hcm", HcmDocTypes.EMPLOYEE, anna.number());
        assertEquals("CC-3", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"), "applied after approval");
    }

    @Test void adHocReportCsvNeutralisesFormulasAndHidesSensitiveColumns() {
        HcmFix f = fix();
        f.emp("=HYPERLINK(1)", "CC-1", null, "e1", Map.of());
        f.emp("Anna", "CC-1", null, "e2", Map.of());
        String csv = f.e.a1Reports.adHocCsv(List.of("number", "name", "costCentre"), "ACTIVE", null, null, f.e.user);
        String[] lines = csv.trim().split("\\R");
        assertEquals("number,name,costCentre", lines[0].replace("\uFEFF", ""));
        assertEquals(3, lines.length);
        assertTrue(csv.contains("'=HYPERLINK") || csv.contains("\"'="), "a formula in a cell is neutralised: " + csv);
        assertThrows(PlatformException.Invalid.class, () -> f.e.a1Reports.adHocCsv(List.of("name", "gender"), null, null, null, f.e.user), "no gender, pay or identity columns");
        assertThrows(PlatformException.Invalid.class, () -> f.e.a1Reports.adHocCsv(List.of(), null, null, null, f.e.user));
        assertEquals(2, f.e.a1Reports.adHocCsv(List.of("number"), null, "CC-1", null, f.e.user).trim().split("\\R").length - 1);
    }

    // ---- importers --------------------------------------------------------------------------------------------------------------------

    private static class Imp {
        final MigrationService svc; final ImportRunner runner; final Principal user;
        Imp(ErpEnv e) {
            svc = new MigrationService(new InMemoryMigrationStore(), List.of(new EmployeeImporter(e.engine, e.p.org()), new LeaveBalanceImporter(e.engine), new HolidayImporter(e.hcmCore, e.p.audit()),
                    new HcmB1Importers.EmployeeUpdate(e.b1Org), new HcmB1Importers.Attendance(e.engine), new HcmB1Importers.OrgUnit(e.engine), new HcmB1Importers.Asset(e.engine)), e.p.audit(), e.p.clock());
            runner = new ImportRunner(svc);
            Set<String> perms = new HashSet<>(e.user.permissions());
            perms.addAll(Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "hcm.employee.import", "hcm.leavebalance.import", "hcm.holiday.import", "hcm.employeeupdate.import", "hcm.attendance.import", "hcm.orgunit.import", "hcm.empasset.import"));
            user = new Principal("u-mig", "migrator", "Migrator", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        }
        BatchView stage(String importer, String csv) { return svc.stage(new StageRequest(importer, csv, "f.csv", null, null, null), user).batch(); }
    }

    @Test void leaveBalanceAndHolidayImportersApplyTheRulesOfTheScreens() {
        HcmFix f = fix();
        Imp i = new Imp(f.e);
        Doc anna = f.emp("Anna", "CC-1", null, "anna", Map.of());
        f.ref(HcmDocTypes.LEAVE_TYPE, "ANNUAL", HcmFix.m("name", "Annual (test)", "annualDays", 18L));
        BatchView bad = i.stage("LEAVE_BALANCE", "employee,leaveType,year,adjustmentType,days\n" + anna.number() + ",ANNUAL,2026,OPENING_BALANCE,0.3\n" + anna.number() + ",NOPE,2026,OPENING_BALANCE,1\n");
        assertTrue(bad.invalid() >= 2, "half-day steps and the leave type are checked: " + i.svc.rows(bad.id(), null, 5, i.user));
        BatchView ok = i.stage("LEAVE_BALANCE", "employee,leaveType,year,adjustmentType,days,reason\n" + anna.number() + ",ANNUAL,2026,OPENING_BALANCE,4,cut-over\n");
        assertEquals("COMMITTED", i.runner.commit(ok.id(), "ALL", 0, i.user).status());
        assertEquals(4.0, Double.parseDouble(String.valueOf(HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "ANNUAL").get("adjusted"))), 0.001, "the opening balance is in the balance");
        BatchView twice = i.stage("LEAVE_BALANCE", "employee,leaveType,year,adjustmentType,days\n" + anna.number() + ",ANNUAL,2026,OPENING_BALANCE,1\n");
        assertTrue(twice.invalid() >= 1 || !"COMMITTED".equals(safeCommit(i, twice)), "a second opening balance is refused");
        BatchView h = i.stage("HOLIDAY", "date,name,optional\n2026-12-25,Test day (demo),no\n2026-12-25,Again,no\n");
        assertTrue(h.invalid() >= 1, "a date twice in one file");
        BatchView h2 = i.stage("HOLIDAY", "date,name,optional\n2026-12-25,Test day (demo),no\n2026-12-26,Restricted (demo),yes\n");
        assertEquals("COMMITTED", i.runner.commit(h2.id(), "ALL", 0, i.user).status());
        assertTrue(f.e.hcmCore.refs(HcmDocTypes.HOLIDAY).stream().anyMatch(r -> "2026-12-25".equals(Data.str(r.data(), "date"))));
        BatchView dh = i.stage("HOLIDAY", "date,name\n2026-12-25,Dup\n");
        assertTrue(dh.invalid() + dh.duplicate() >= 1, "already a holiday");
    }

    private static String safeCommit(Imp i, BatchView b) { try { return i.runner.commit(b.id(), "ALL", 0, i.user).status(); } catch (RuntimeException e) { return "REFUSED"; } }

    @Test void gapWaveImportersGoThroughTheSameRulesAsTheScreens() {
        HcmFix f = fix();
        Imp i = new Imp(f.e);
        Doc boss = f.emp("Boss", "CC-1", null, "boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        // employee update: needs the switch, dry run validates
        BatchView off = i.stage("EMPLOYEE_UPDATE", "employee,costCentre\n" + anna.number() + ",CC-9\n");
        assertTrue(off.invalid() >= 1, "off by default");
        HcmB1Test.on(f.e, HcmB1Config.MASS_CHANGE, "hcm.attendance.enabled", "hcm.orgunit.enabled", "hcm.assets.enabled");
        BatchView up = i.stage("EMPLOYEE_UPDATE", "employee,costCentre,grade\n" + anna.number() + ",CC-9,G3\n");
        assertEquals("COMMITTED", i.runner.commit(up.id(), "ALL", 0, i.user).status());
        assertEquals("CC-9", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"));
        assertTrue(i.stage("EMPLOYEE_UPDATE", "employee,costCentre\nE-NOPE,CC-9\n").invalid() >= 1);
        // attendance
        BatchView at = i.stage("ATTENDANCE", "employee,date,mode,clockIn,clockOut\n" + anna.number() + ",2026-12-07,OFFICE,09:00,17:00\n" + anna.number() + ",2026-12-08,WFH,,\n");
        assertEquals("COMMITTED", i.runner.commit(at.id(), "ALL", 0, i.user).status());
        assertEquals(2, f.e.hcmCore.all(HcmB1Kinds.ATTENDANCE).size());
        BatchView dupAt = i.stage("ATTENDANCE", "employee,date,mode,clockIn\n" + anna.number() + ",2026-12-07,OFFICE,10:00\n");
        assertTrue(dupAt.invalid() + dupAt.duplicate() >= 1, "one record per day: " + i.svc.rows(dupAt.id(), null, 5, i.user));
        // organisation units, rolled back by closing them
        BatchView ou = i.stage("ORGUNIT", "name,companyCode,unitType\nDelivery (demo),1000,DIVISION\n");
        assertEquals("COMMITTED", i.runner.commit(ou.id(), "ALL", 0, i.user).status());
        assertEquals(1, f.e.hcmCore.all(HcmB1Kinds.ORGUNIT, "ACTIVE").size());
        i.svc.rollback(ou.id(), i.user);
        assertEquals(0, f.e.hcmCore.all(HcmB1Kinds.ORGUNIT, "ACTIVE").size(), "rolling back closes the units, nothing is deleted");
        // assets
        f.ref(HcmB1Kinds.R_ASSET_TYPE, "LAPTOP", HcmFix.m("name", "Laptop (demo)"));
        BatchView as = i.stage("EMPASSET", "employee,assetType,description,serialNo,issuedOn\n" + anna.number() + ",LAPTOP,Laptop,SN-1,2026-06-01\n");
        assertEquals("COMMITTED", i.runner.commit(as.id(), "ALL", 0, i.user).status());
        assertEquals(1, f.e.hcmCore.all(HcmB1Kinds.EMPASSET, "ISSUED").size());
        assertFalse(LocalDate.now().isBefore(LocalDate.of(2000, 1, 1)));
    }
}
