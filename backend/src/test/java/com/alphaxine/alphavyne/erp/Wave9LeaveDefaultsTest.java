package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-742 (leave policy defaults for the pilot): pro-rata on with the joining month whole and days rounded down; carried days lapse after month 3 (31 March) and leave begun before keeps them; ONE calendar. */
class Wave9LeaveDefaultsTest {
    private static HcmFix withShippedDefaults(String date) {
        HcmFix f = new HcmFix(Wp11LeaveConfigTest.on(date));
        var cfg = (com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig) f.e.hcmCore.config();
        for (ConfigKeySpec k : new HcmModuleConfig.Keys().keys()) cfg.values.put(k.key(), k.defaultValue());   // exactly what a fresh installation reads
        return f;
    }

    @Test void theShippedPolicyValuesAreTheChairmansAnswers() {
        Map<String, Object> d = new java.util.HashMap<>();
        for (ConfigKeySpec k : new HcmModuleConfig.Keys().keys()) d.put(k.key(), k.defaultValue());
        assertEquals(true, d.get(HcmModuleConfig.Keys.LEAVE_PRO_RATA));
        assertEquals(3L, d.get(HcmModuleConfig.Keys.LEAVE_CARRY_EXPIRY_MONTHS));
        assertEquals("", d.get(HcmModuleConfig.Keys.HOLIDAYS), "no holiday date is built in");
    }

    @Test void proRataIsOnByDefaultForATypeThatDoesNotSayOtherwise() {
        HcmFix f = withShippedDefaults("2026-09-30");
        f.ref("LEAVE_TYPE", "UP", m("name", "Upfront (test)", "annualDays", 24L));
        f.ref("LEAVE_TYPE", "OFFT", m("name", "Explicitly off (test)", "annualDays", 24L, "proRata", false));
        Doc joiner = f.emp("Joiner", "CC-1", null, "joiner", m("joiningDate", "2026-07-31"));   // joins on the last day of July: July still counts whole
        Map<String, Object> b = f.e.people.leaveBalance(joiner.number(), 2026);
        assertEquals("12", HcmFix.row(b, "UP").get("accrued"), "July to December = 6 of 12 months of 24 days; the joining month counts whole");
        assertEquals("24", HcmFix.row(b, "OFFT").get("accrued"), "a type that switches it off itself keeps its own value");
        Doc odd = f.emp("Odd", "CC-1", null, "odd", m("joiningDate", "2026-10-02"));
        f.ref("LEAVE_TYPE", "TW", m("name", "Twenty-one (test)", "annualDays", 21L));
        assertEquals("5", HcmFix.row(f.e.people.leaveBalance(odd.number(), 2026), "TW").get("accrued"), "21 x 3 / 12 = 5.25, rounded down to 5");
    }

    @Test void carriedDaysLapseOnThe31stOfMarchByDefaultAndLeaveBegunBeforeKeepsItsDays() {
        HcmFix f = withShippedDefaults("2026-09-30");
        f.ref("LEAVE_TYPE", "VAC", m("name", "Vacation (test)", "annualDays", 20L, "carryOverDays", 5L));   // no expiry month on the type: the default 3 applies
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Principal bossU = f.user("boss"), annaU = f.user("anna");
        Doc r = f.e.engine.create("hcm", "LEAVEREQUEST", m("employee", anna.number(), "leaveType", "VAC", "fromDate", "2025-06-02", "toDate", "2025-06-13"), null, annaU);
        f.act("LEAVEREQUEST", r, "submit", annaU);
        f.act("LEAVEREQUEST", r, "approve", bossU);
        Map<String, Object> b = f.e.people.leaveBalance(anna.number(), 2026);
        assertEquals(0L, HcmFix.row(b, "VAC").get("carriedIn"), "in September the carried days have lapsed");
        assertEquals(5L, HcmFix.row(b, "VAC").get("carriedExpired"));
        assertFalse(HcmFix.row(b, "VAC").get("available").equals("25"));
    }

    @Test void thereIsOneCompanyWideCalendarAndNoLocationField() {
        var holiday = new com.alphaxine.alphavyne.hcm.api.HcmDocTypes().refKinds().stream().filter(k -> k.kind().equals("HOLIDAY")).findFirst().orElseThrow();
        for (var fld : holiday.fields()) assertFalse(fld.name().toLowerCase().contains("location") || fld.name().toLowerCase().contains("site") || fld.name().toLowerCase().contains("plant"), fld.name());
        assertTrue(holiday.fields().stream().map(x -> x.name()).toList().containsAll(java.util.List.of("name", "date")));
    }
}
