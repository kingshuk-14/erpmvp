package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmB1Kinds;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW2Config;
import com.alphaxine.alphavyne.hcm.internal.service.HcmW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM gap wave 2 over the real services with in-memory stores: every switch is off by default, then each feature is turned on. Demo-labelled data only. */
public class HcmW2Test {
    private static HcmW2Service svc(ErpEnv env) {
        for (var k : new HcmW2Config().keys()) env.p.config().values.putIfAbsent(k.key(), k.defaultValue());
        return new HcmW2Service(env.hcmCore, env.scope, env.engine, null, List.of(), List.of());
    }

    private static void on(ErpEnv env, String... keys) { for (String k : keys) env.p.config().values.put(k, true); }

    @Test
    public void compaRatio() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        Principal hr = f.e.user;
        assertThrows(PlatformException.Conflict.class, () -> s.compaRatio(null, hr), "off by default");
        on(f.e, HcmW2Config.COMPA);
        f.ref("PAY_GRADE", "G1", HcmFix.m("name", "Grade 1 (demo)", "currency", "INR", "minSalary", 800000L, "maxSalary", 1200000L, "midSalary", 1000000L));
        Doc a = f.emp("Anna", "CC-1", null, "anna", Map.of());
        Doc b = f.emp("Raj", "CC-1", null, "raj", Map.of());
        f.e.hcmCore.insert(HcmDocTypes.SALARY, "ACTIVE", null, HcmFix.m("employee", a.number(), "effectiveDate", "2026-01-01", "payGrade", "G1", "annualBase", 900000L, "currency", "INR"), "t");
        f.e.hcmCore.insert(HcmDocTypes.SALARY, "ACTIVE", null, HcmFix.m("employee", b.number(), "effectiveDate", "2026-01-01", "payGrade", "G1", "annualBase", 1300000L, "currency", "INR"), "t");
        Map<String, Object> r = s.compaRatio(null, hr);
        @SuppressWarnings("unchecked") Map<String, Object> g = ((List<Map<String, Object>>) r.get("grades")).get(0);
        assertEquals(2L, g.get("people"));
        assertEquals(11000L, g.get("avgCompaRatioBps"), "(90% + 130%) / 2");
        assertEquals(1L, g.get("aboveMax"));
        assertFalse(r.containsKey("rows"), "no individual rows unless switched on");
        on(f.e, HcmW2Config.COMPA_INDIVIDUAL);
        assertEquals(2, ((List<?>) s.compaRatio("G1", hr).get("rows")).size());
        assertThrows(PlatformException.Forbidden.class, () -> s.compaRatio(null, f.user("anna")), "all-scope HR only");
    }

    @Test
    public void rates() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        assertThrows(PlatformException.Conflict.class, () -> s.perDiem("A", null, "2026-12-01", 2), "off by default");
        on(f.e, HcmW2Config.RATES);
        assertThrows(PlatformException.NotFound.class, () -> s.perDiem("A", null, "2026-12-01", 2), "no rate entered");
        f.ref("PERDIEM_RATE", "PD1", HcmFix.m("name", "Metro (demo)", "locationClass", "A", "currency", "INR", "ratePerDayMinor", 250000L, "effectiveFrom", "2026-01-01"));
        f.ref("PERDIEM_RATE", "PD2", HcmFix.m("name", "Metro from Dec (demo)", "locationClass", "A", "currency", "INR", "ratePerDayMinor", 300000L, "effectiveFrom", "2026-12-01"));
        assertEquals(500000L, s.perDiem("A", null, "2026-06-01", 2).get("totalMinor"));
        assertEquals(600000L, s.perDiem("A", null, "2026-12-05", 2).get("totalMinor"), "the newer rate applies from its date");
        f.ref("MILEAGE_RATE", "M1", HcmFix.m("name", "Car (demo)", "vehicleType", "CAR", "currency", "INR", "ratePerKmMinor", 1200L, "effectiveFrom", "2026-01-01"));
        assertEquals(12000L, s.mileage("car", "2026-06-01", 10).get("totalMinor"));
        assertThrows(PlatformException.Invalid.class, () -> s.mileage("CAR", null, 0));
    }

    @Test
    public void duplicatesAndExport() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        f.doc("CANDIDATE", HcmFix.m("name", "Cand One (demo)", "email", "one@example.invalid", "phone", "+91 98765 43210", "source", "OTHER"));
        f.doc("CANDIDATE", HcmFix.m("name", "Cand Two (demo)", "email", "two@example.invalid", "phone", "098765-43210", "source", "OTHER"));
        assertEquals(1, s.duplicates().size(), "the same phone number in two spellings");
        Doc a = f.emp("Anna", "CC-1", null, "anna", Map.of());
        assertThrows(PlatformException.Conflict.class, () -> s.export(a.number(), f.e.user), "off by default");
        on(f.e, HcmW2Config.DSAR_EXPORT);
        Map<String, Object> x = s.export(a.number(), f.e.user);
        assertNotNull(x.get("employee"));
        assertTrue(((List<?>) x.get("notExported")).contains("GRIEVANCE"));
        assertThrows(PlatformException.Forbidden.class, () -> s.export(a.number(), f.user("anna")));
    }

    @Test
    public void erasureRefusals() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        Doc a = f.emp("Anna", "CC-1", null, "anna", Map.of());
        assertThrows(PlatformException.Conflict.class, () -> s.erase(a.number(), "X", f.e.user), "off by default");
        on(f.e, HcmW2Config.DSAR_ERASE);
        assertThrows(PlatformException.Invalid.class, () -> s.erase(a.number(), "NOPE", f.e.user), "needs a request");
        Doc req = f.e.hcmCore.insert(HcmB1Kinds.DSAR, "IN_PROGRESS", null, HcmFix.m("employee", a.number(), "requestType", "ERASURE", "receivedOn", "2026-12-01"), "t");
        assertThrows(PlatformException.Conflict.class, () -> s.erase(a.number(), req.number(), f.e.user), "an active employee is not erased");
    }

    @Test
    public void erasureSucceedsAfterRetention() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        on(f.e, HcmW2Config.DSAR_ERASE);
        Doc a = f.emp("Anna Leaver", "CC-1", null, "anna", Map.of());
        Doc left = f.e.hcmCore.save(a.withStatus("TERMINATED").put("lastDay", "2010-01-31"), "t");
        Doc req = f.e.hcmCore.insert(HcmB1Kinds.DSAR, "IN_PROGRESS", null, HcmFix.m("employee", a.number(), "requestType", "ERASURE", "receivedOn", "2026-12-01"), "t");
        assertThrows(PlatformException.Conflict.class, () -> s.erase(a.number(), req.number(), f.e.user), "retention period not configured: refuse");
        f.e.p.config().values.put("privacy.retention.employee_record_years_after_exit", 8L);
        f.e.p.config().values.put(HcmW2Config.ERASE_FIELDS, List.of("name"));
        Map<String, Object> r = s.erase(a.number(), req.number(), f.e.user);
        assertEquals(a.number(), r.get("employee"));
        assertEquals("ERASED", Data.str(f.e.hcmCore.employee(a.number()).data(), "name"));
        assertEquals("TERMINATED", f.e.hcmCore.employee(a.number()).status());
    }

    @Test
    public void offerLink() {
        HcmFix f = new HcmFix();
        HcmW2Service s = svc(f.e);
        Doc cand = f.doc("CANDIDATE", HcmFix.m("name", "Candice Applicant (demo)", "email", "c@example.invalid", "source", "OTHER"));
        Doc app = f.e.hcmCore.insert(HcmDocTypes.APPLICATION, "OFFER", null, HcmFix.m("candidate", cand.number()), "t");
        Doc offer = f.e.hcmCore.insert(HcmDocTypes.OFFER, "SENT", null, "INR", 1000000L, HcmFix.m("application", app.number(), "jobTitle", "Analyst (demo)", "annualBase", 1000000L, "currency", "INR", "startDate", "2027-02-01", "employmentType", "PERMANENT", "expiryDate", "2027-12-31", "letter", "Dear candidate (demo letter)"), "t");
        assertThrows(PlatformException.Conflict.class, () -> s.offerLink(offer.number(), f.e.user), "off by default");
        on(f.e, HcmW2Config.OFFER_ACCEPT);
        assertThrows(PlatformException.NotFound.class, () -> s.offerView("not-a-real-token-at-all-0123456789"));
        String token = (String) s.offerLink(offer.number(), f.e.user).get("token");
        assertEquals("Analyst (demo)", s.offerView(token).get("jobTitle"));
        assertThrows(PlatformException.Invalid.class, () -> s.offerDecide(token, "ACCEPT", "Somebody Else", true), "name must match");
        assertThrows(PlatformException.Invalid.class, () -> s.offerDecide(token, "ACCEPT", "Candice Applicant (demo)", false), "needs the confirmation");
        assertEquals("ACCEPTED", s.offerDecide(token, "ACCEPT", "Candice Applicant (demo)", true).get("result"));
        assertEquals("ACCEPTED", f.e.hcmCore.store().find(HcmDocTypes.OFFER, offer.number()).orElseThrow().status());
        assertThrows(PlatformException.NotFound.class, () -> s.offerView(token), "the link is used up");
    }

    @Test
    public void bankRevealIsLogged() {
        HcmFix f = new HcmFix();
        var cfg = new com.alphaxine.alphavyne.platform.testsupport.MapConfig();
        var log = new com.alphaxine.alphavyne.platform.privacy.internal.ReadLogService(new com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores(), cfg, new com.alphaxine.alphavyne.platform.testsupport.RecordingAudit(), f.e.p.clock());
        var scope = new com.alphaxine.alphavyne.hcm.internal.service.ScopeService(f.e.hcmCore).withReadLog(log);
        Doc bank = new Doc(1, HcmB1Kinds.EMPBANK, "B-1", null, "ACTIVE", null, null, null, 0, HcmFix.m("accountNumber", "123456789012"), "t", java.time.Instant.now(), "t", java.time.Instant.now(), 0);
        Principal hr = f.e.user;
        assertTrue(hr.has("hcm.empbank.reveal"), "fixture: the demo admin may reveal");
        scope.redact(hr, bank);
        assertEquals(0, log.entries(null, null, null, 10).size(), "off by default");
        cfg.put(com.alphaxine.alphavyne.platform.privacy.internal.ReadLogService.ENABLED, true);
        assertEquals("123456789012", Data.str(scope.redact(hr, bank).data(), "accountNumber"));
        assertEquals(1, log.entries(null, null, null, 10).size());
        Principal masked = f.only("m", "hcm.module.access");
        assertTrue(Data.str(scope.redact(masked, bank).data(), "accountNumber").startsWith("*"));
        assertEquals(1, log.entries(null, null, null, 10).size(), "a masked view is not a reveal");
    }

    @Test
    public void bankAccountEncryptionWithDualRead() {
        HcmFix f = new HcmFix();
        HcmW2Service w2 = svc(f.e);
        var cfg = new com.alphaxine.alphavyne.platform.testsupport.MapConfig();
        java.util.Map<String, String> keys = new java.util.HashMap<>(java.util.Map.of("K1", "k1-key-material-0123456789-0123456789-abcdef"));
        var cipher = new com.alphaxine.alphavyne.platform.secrets.internal.AesFieldCipher(cfg, r -> java.util.Optional.ofNullable(keys.get(r)));
        f.e.scope.withCipher(cipher);
        f.e.b1Privacy.withCipher(cipher);
        on(f.e, "hcm.bank.enabled");
        Doc anna = f.emp("Anna", "CC-1", null, "anna", Map.of());
        Principal annaU = f.user("anna");
        // before the switch: stored as before
        Doc plain = f.e.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B (demo)", "accountNumber", "1234 5678 9012", "primary", true), null, annaU);
        assertEquals("123456789012", Data.str(f.e.hcmCore.store().find(HcmB1Kinds.EMPBANK, plain.number()).orElseThrow().data(), "accountNumber"));
        // switch on without a usable key: refuses, nothing stored in clear
        on(f.e, HcmW2Config.BANK_ENCRYPT);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B2", "accountNumber", "99999999"), null, annaU));
        cfg.put(com.alphaxine.alphavyne.platform.secrets.internal.AesFieldCipher.ENABLED, true).put(com.alphaxine.alphavyne.platform.secrets.internal.AesFieldCipher.KEYS, List.of("k1=K1")).put(com.alphaxine.alphavyne.platform.secrets.internal.AesFieldCipher.ACTIVE, "k1");
        Doc enc = f.e.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B2", "accountNumber", "99999999"), null, annaU);
        assertTrue(Data.str(f.e.hcmCore.store().find(HcmB1Kinds.EMPBANK, enc.number()).orElseThrow().data(), "accountNumber").startsWith("enc:v1:k1:"));
        // reads: masked for the person (last four), clear for the reveal holder, old plain value still readable (dual read)
        assertEquals("****9999", Data.str(f.e.scope.redact(f.only("viewer", "hcm.module.access"), f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, enc.number(), annaU)).data(), "accountNumber"));
        assertEquals("99999999", Data.str(f.e.scope.redact(f.e.user, f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, enc.number(), f.e.user)).data(), "accountNumber"));
        assertEquals("123456789012", Data.str(f.e.scope.redact(f.e.user, f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, plain.number(), f.e.user)).data(), "accountNumber"));
        // migration encrypts the old value; running it again changes nothing
        assertEquals(1L, w2.migrateBankEncryption(f.e.user).get("changed"));
        assertEquals(0L, w2.migrateBankEncryption(f.e.user).get("changed"));
        assertEquals("123456789012", Data.str(f.e.scope.redact(f.e.user, f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, plain.number(), f.e.user)).data(), "accountNumber"));
        // key lost: a person sees nothing of it, the reveal holder gets a refusal
        keys.clear();
        assertEquals("????".length(), Data.str(f.e.scope.redact(f.only("viewer", "hcm.module.access"), f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, enc.number(), annaU)).data(), "accountNumber").length());
        assertThrows(PlatformException.class, () -> f.e.scope.redact(f.e.user, f.e.engine.get("hcm", HcmB1Kinds.EMPBANK, enc.number(), f.e.user)));
    }

    @Test
    public void leaveCountingCanUseTheSharedCalendar() {
        HcmFix f = new HcmFix();
        svc(f.e);
        var cal = new com.alphaxine.alphavyne.platform.calendar.internal.SharedCalendarService(f.e.p.records(), f.e.p.clock());
        f.e.people.withCalendar(cal);
        var st = f.e.p.records().of("calendar");
        java.time.Instant at = java.time.Instant.parse("2026-12-01T00:00:00Z");
        st.insert(new Doc(0, "ref.CALENDAR", "SHARED1", null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("name", "Shared (demo)")), "t", at, "t", at, 0));
        st.insert(new Doc(0, "ref.CAL_DAY", "D1", null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("calendar", "SHARED1", "date", "2026-12-24", "name", "Demo day", "optional", false)), "t", at, "t", at, 0));
        Doc e = f.emp("Anna", "CC-1", null, "anna", Map.of());
        java.time.LocalDate from = java.time.LocalDate.of(2026, 12, 21), to = java.time.LocalDate.of(2026, 12, 25);
        assertEquals(5, f.e.people.workingDays(from, to, e), "no calendar named: HCM's own list, which is empty");
        f.e.p.config().values.put(HcmW2Config.CALENDAR, "SHARED1");
        assertEquals(4, f.e.people.workingDays(from, to, e), "the shared calendar's holiday is not a working day");
        assertFalse(f.e.people.isWorkingDay(java.time.LocalDate.of(2026, 12, 24), e));
        f.e.p.config().values.put(HcmW2Config.CALENDAR, "NOPE");
        assertThrows(PlatformException.NotFound.class, () -> f.e.people.workingDays(from, to, e), "fails closed");
    }
}
