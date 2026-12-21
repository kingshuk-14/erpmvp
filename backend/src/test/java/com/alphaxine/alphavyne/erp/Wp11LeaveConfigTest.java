package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-11: leave, holiday and calendar configuration. Entitlements, holidays and the carry-over rule come from data; nothing of a policy or a country is built in. */
class Wp11LeaveConfigTest {
    static Clock on(String date) { return Clock.fixed(Instant.parse(date + "T10:00:00Z"), ZoneOffset.UTC); }

    Doc leave(HcmFix f, Doc emp, String type, String from, String to, Principal by) {
        return f.e.engine.create("hcm", "LEAVEREQUEST", m("employee", emp.number(), "leaveType", type, "fromDate", from, "toDate", to), null, by);
    }

    void approved(HcmFix f, Doc emp, String type, String from, String to, Principal who, Principal boss) {
        Doc r = leave(f, emp, type, from, to, who);
        f.act("LEAVEREQUEST", r, "submit", who);
        f.act("LEAVEREQUEST", r, "approve", boss);
    }

    @Test void holidayAndLeaveTypeKindsExistAndTheRealSeedIsEmpty() {
        HcmDocTypes types = new HcmDocTypes();
        List<RefKind> kinds = types.refKinds();
        assertTrue(kinds.stream().anyMatch(k -> k.kind().equals("HOLIDAY")), "HOLIDAY reference kind");
        assertTrue(kinds.stream().anyMatch(k -> k.kind().equals("LEAVE_TYPE")), "LEAVE_TYPE reference kind");
        HcmFix f = new HcmFix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        assertTrue(((List<?>) f.e.people.leaveBalance(anna.number(), 2026).get("rows")).isEmpty(), "no leave type is built in: nothing is entitled until the customer enters a policy");
        assertTrue(f.e.refs.list("hcm", "HOLIDAY", f.e.user).isEmpty(), "no holiday is built in");
    }

    @Test void theDemoSeedIsFlaggedDemoAndLeftOutOfStatutoryReports() {
        List<RefSeed> seed = new HcmDocTypes().demoReferenceData();
        List<RefSeed> leave = seed.stream().filter(s -> s.kind().equals("LEAVE_TYPE")).toList();
        assertFalse(leave.isEmpty());
        for (RefSeed s : leave) assertEquals(true, s.fields().get("demo"), s.code() + " is flagged DEMO");
        assertTrue(seed.stream().noneMatch(s -> s.kind().equals("HOLIDAY")), "no demo holidays: a calendar is a statutory-looking constant");
        HcmFix f = new HcmFix();
        for (RefSeed s : leave) f.ref("LEAVE_TYPE", s.code(), s.fields());
        f.ref("LEAVE_TYPE", "REAL", m("name", "Customer policy", "annualDays", 22L));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Map<String, Object> all = f.e.people.leaveBalance(anna.number(), 2026);
        assertEquals(true, HcmFix.row(all, "ANNUAL").get("demo"), "the screen can show the DEMO flag");
        assertEquals(false, HcmFix.row(all, "REAL").get("demo"));
        Map<String, Object> stat = f.e.people.leaveBalance(anna.number(), 2026, true);
        List<?> rows = (List<?>) stat.get("rows");
        assertEquals(1, rows.size(), "statutory report: demo types excluded");
        assertEquals("REAL", ((Map<?, ?>) rows.get(0)).get("leaveType"));
    }

    @Test void entitlementComesFromConfigurationAndAChangeIsPickedUp() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "CUST", m("name", "Customer (test)", "annualDays", 21L));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        assertEquals("21", HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "CUST").get("entitled"));
        f.e.refs.update("hcm", "LEAVE_TYPE", "CUST", new ReferenceService.Change("CUST", true, m("name", "Customer (test)", "annualDays", 25L)), f.e.user);
        assertEquals("25", HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "CUST").get("entitled"));
        f.ref("LEAVE_TYPE", "FREE", m("name", "No limit (test)"));
        assertEquals("unlimited", HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "FREE").get("entitled"));
    }

    @Test void workingDaysAreMondayToFridayMinusConfiguredHolidays() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "L", m("name", "Unlimited (test)"));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Principal annaU = f.user("anna");
        assertEquals(2L, ((Number) leave(f, anna, "L", "2026-12-18", "2026-12-21", annaU).data().get("days")).longValue(), "Friday and Monday; the weekend does not count");
        assertEquals(5L, ((Number) leave(f, anna, "L", "2026-12-21", "2026-12-25", annaU).data().get("days")).longValue(), "no holiday configured: all five");
        f.ref("HOLIDAY", "H1", m("name", "Customer holiday (test)", "date", "2026-12-25"));
        assertEquals(4L, ((Number) leave(f, anna, "L", "2026-12-21", "2026-12-25", annaU).data().get("days")).longValue(), "the holiday record takes one day out");
        f.e.refs.update("hcm", "HOLIDAY", "H1", new ReferenceService.Change("H1", false, m("name", "Customer holiday (test)", "date", "2026-12-25")), f.e.user);
        assertEquals(5L, ((Number) leave(f, anna, "L", "2026-12-21", "2026-12-25", annaU).data().get("days")).longValue(), "a switched-off holiday does not count");
        assertThrows(PlatformException.Invalid.class, () -> leave(f, anna, "L", "2026-12-26", "2026-12-27", annaU), "a weekend alone has no working days");
    }

    @Test void theLegacyHolidaySettingIsStillRead() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "L", m("name", "Unlimited (test)"));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        ((com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig) f.e.hcmCore.config()).values.put(HcmModuleConfig.Keys.HOLIDAYS, "2026-12-23");
        assertEquals(4L, ((Number) leave(f, anna, "L", "2026-12-21", "2026-12-25", f.user("anna")).data().get("days")).longValue());
    }

    @Test void proRataForAMidYearJoinerIsOffByDefaultAndCountsFromTheJoiningMonth() {
        HcmFix f = new HcmFix(on("2026-09-30"));
        f.ref("LEAVE_TYPE", "UP", m("name", "Upfront (test)", "annualDays", 24L, "proRata", true));
        f.ref("LEAVE_TYPE", "MO", m("name", "Monthly (test)", "annualDays", 24L, "accrual", "MONTHLY", "proRata", true));
        f.ref("LEAVE_TYPE", "OFF", m("name", "Flag off (test)", "annualDays", 24L, "proRata", false));
        Doc joiner = f.emp("Joiner", "CC-1", null, "joiner", m("joiningDate", "2026-07-15"));
        Doc veteran = f.emp("Veteran", "CC-1", null, "vet", m("joiningDate", "2020-01-10"));
        Map<String, Object> b = f.e.people.leaveBalance(joiner.number(), 2026);
        assertEquals("12", HcmFix.row(b, "UP").get("accrued"), "July to December: 6 of 12 months of 24 days");
        assertEquals("6", HcmFix.row(b, "MO").get("accrued"), "July, August, September accrued by 30 September: 3 of 12 months");
        assertEquals("24", HcmFix.row(b, "OFF").get("accrued"), "flag off: the full entitlement, exactly as before");
        Map<String, Object> v = f.e.people.leaveBalance(veteran.number(), 2026);
        assertEquals("24", HcmFix.row(v, "UP").get("accrued"), "a joiner of an earlier year is unaffected");
        assertEquals("18", HcmFix.row(v, "MO").get("accrued"), "nine months of 24 days");
        Doc future = f.emp("Future", "CC-1", null, "future", m("joiningDate", "2027-02-01"));
        assertEquals("0", HcmFix.row(f.e.people.leaveBalance(future.number(), 2026), "UP").get("accrued"), "not yet employed in the year");
    }

    @Test void theCarryOverCapIsAppliedAndCarriedDaysExpireAfterTheConfiguredMonth() {
        HcmFix f = new HcmFix(on("2026-09-30"));
        f.ref("LEAVE_TYPE", "VAC", m("name", "Vacation (test)", "annualDays", 20L, "carryOverDays", 5L, "carryOverExpiryMonths", 3L));
        f.ref("LEAVE_TYPE", "NOEXP", m("name", "No expiry (test)", "annualDays", 20L, "carryOverDays", 5L, "carryOverExpiryMonths", 0L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Principal bossU = f.user("boss"), annaU = f.user("anna");
        approved(f, anna, "VAC", "2025-06-02", "2025-06-13", annaU, bossU);     // 10 days taken of 20: 10 unused, the cap is 5
        approved(f, anna, "NOEXP", "2025-07-07", "2025-07-18", annaU, bossU);
        // in September, after the March expiry: nothing used the carried days, so they lapsed; the type without an expiry keeps them
        Map<String, Object> b = f.e.people.leaveBalance(anna.number(), 2026);
        assertEquals(0L, HcmFix.row(b, "VAC").get("carriedIn"));
        assertEquals(5L, HcmFix.row(b, "VAC").get("carriedExpired"), "cap applied (5 of 10 unused), then expired");
        assertEquals(5L, HcmFix.row(b, "NOEXP").get("carriedIn"), "cap applied, no expiry");
        assertEquals("20", HcmFix.row(b, "VAC").get("available"));
        assertEquals("25", HcmFix.row(b, "NOEXP").get("available"));
        // a request in February (before the expiry) may use the carried days: 22 working days need 20 + 5 > 22
        Doc feb = leave(f, anna, "VAC", "2026-02-02", "2026-03-03", annaU);   // 22 working days
        assertEquals("SUBMITTED", f.act("LEAVEREQUEST", feb, "submit", annaU).status());
        // a request starting in April: the 22 days started before the expiry consumed all 5 carried days, which therefore still count: 20 + 5 - 22 = 3 left
        Doc apr4 = leave(f, anna, "VAC", "2026-04-06", "2026-04-09", annaU);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.act("LEAVEREQUEST", apr4, "submit", annaU));
        assertTrue(ex.errors().toString().contains("Balance of VAC"), ex.errors().toString());
        Doc apr3 = leave(f, anna, "VAC", "2026-04-06", "2026-04-08", annaU);
        assertEquals("SUBMITTED", f.act("LEAVEREQUEST", apr3, "submit", annaU).status());
        // the 22 days consumed 5 carried days before the expiry, so they still count and 3 of the year's own days remain
        Map<String, Object> after = f.e.people.leaveBalance(anna.number(), 2026);
        assertEquals(5L, HcmFix.row(after, "VAC").get("carriedIn"), "carried days used before the expiry stay in the balance");
        assertEquals(0L, HcmFix.row(after, "VAC").get("carriedExpired"));
        assertEquals("0", HcmFix.row(after, "VAC").get("available"), "20 + 5 carried - 22 - 3 pending");
    }

    @Test void theSixteenHourDailyCapStaysAsALabelledDataIntegrityGuard() {
        var spec = new HcmModuleConfig.Keys().keys().stream().filter(k -> k.key().equals(HcmModuleConfig.Keys.MAX_DAILY_HOURS)).findFirst().orElseThrow();
        assertTrue(spec.description().contains("DATA-INTEGRITY GUARD"), spec.description());
        assertEquals(16L, ((Number) spec.defaultValue()).longValue());
    }
}
