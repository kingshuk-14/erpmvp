package com.alphaxine.alphavyne.platform.masterdata.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-10: GSTIN / PAN structure, state code, check character; off by default; legacy records warn, new ones are refused only when blocking. */
class TaxIdCheckTest {
    static final Set<String> STATES = Set.of("07", "19", "27", "29", "33");
    static final Set<String> HOLDERS = Set.of("A", "B", "C", "F", "G", "H", "J", "K", "L", "P", "T");
    final TaxIdCheck c = new TaxIdCheck(STATES, HOLDERS);

    @Test void knownGoodGstinsPass() {
        assertTrue(c.check("27AAPFU0939F1ZV").ok(), c.check("27AAPFU0939F1ZV").problems().toString());   // a widely published specimen
        assertTrue(c.check("29AABCT1332L1ZE").ok() || c.check("29AABCT1332L1Z" + TaxIdCheck.checkChar("29AABCT1332L1Z")).ok());
        for (String first14 : List.of("07AAACR5055K1Z", "19AAGCA1234B1Z", "33AABCS9999C1Z"))
            assertTrue(c.check(first14 + TaxIdCheck.checkChar(first14)).ok(), first14);
    }

    @Test void everySingleCharacterCorruptionOfTheCheckedPartIsCaught() {
        String good = "27AAPFU0939F1ZV";
        int caught = 0;
        for (int i = 0; i < 14; i++) {
            char o = good.charAt(i);
            char n = o == 'Q' ? 'R' : o == '7' ? '8' : o == '0' ? '1' : (Character.isDigit(o) ? (char) (o + 1 > '9' ? '0' : o + 1) : (char) (o + 1 > 'Z' ? 'A' : o + 1));
            String bad = good.substring(0, i) + n + good.substring(i + 1);
            if (!c.check(bad).ok()) caught++;
        }
        assertEquals(14, caught, "a single wrong character is always reported (structure, state code or check character)");
    }

    @Test void problemsAreNamedInPlainWords() {
        assertTrue(c.check("27AAPFU0939F1ZA").problems().get(0).contains("check character"));
        assertTrue(c.check("40AAPFU0939F1ZV").problems().stream().anyMatch(p -> p.contains("State code 40")));
        assertTrue(c.check("27AAPFU0939F1XV").problems().stream().anyMatch(p -> p.contains("14th")));
        assertTrue(c.check("27AAPZU0939F1ZV").problems().stream().anyMatch(p -> p.contains("holder type")));
        assertTrue(c.check("27AAPFU09X9F1ZV").problems().stream().anyMatch(p -> p.contains("5 letters, 4 digits")));
        assertTrue(c.check("12345").problems().get(0).contains("15-character GSTIN or a 10-character PAN"));
        assertTrue(c.check("27aapfu0939f1zv").problems().contains("Use capital letters."));
    }

    @Test void panStructure() {
        assertTrue(c.check("AAPFU0939F").ok());
        assertFalse(c.check("AAPFU09390").ok());
        assertFalse(c.check("AAAZU0939F").ok());
        assertFalse(c.check("1APFU0939F").ok());
        assertEquals(TaxIdCheck.Kind.PAN, c.check("AAPFU0939F").kind());
        assertEquals(TaxIdCheck.Kind.GSTIN, c.check("27AAPFU0939F1ZV").kind());
    }

    // ---- through the service ----------------------------------------------------------------------------------

    static final class Cfg implements ConfigApi {
        final Map<String, Object> v = new LinkedHashMap<>();
        @Override public Optional<Object> value(String k, String s) { return Optional.ofNullable(v.get(k)); }
        @Override public String string(String k, String s) { return String.valueOf(v.getOrDefault(k, "")); }
        @Override public long number(String k, String s) { return 0; }
        @Override public boolean bool(String k, String s) { return Boolean.TRUE.equals(v.get(k)); }
        @Override public List<String> stringList(String k, String s) { Object o = v.get(k); return o instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of(); }
    }

    private MasterDataService.PartnerRequest bp(String taxId, String country) {
        return new MasterDataService.PartnerRequest("ORGANISATION", "Acme", taxId, country, null, null, null, null, List.of("CUSTOMER"), null, null);
    }

    private MasterDataService svc(TestEnv env, Cfg cfg) {
        return new MasterDataService(env.mdStore, env.numbering, env.audit, env.clock, cfg);
    }

    @Test void panProblemIsThePublicHolderLetterCheckAndFailsClosedWithoutConfiguration() {
        TestEnv env = new TestEnv();
        Cfg cfg = new Cfg(); cfg.v.put("a15.pan.holder_letters", List.copyOf(HOLDERS));
        MasterDataService md = svc(env, cfg);
        assertEquals(null, md.panProblem("AAAPA1234A"), "well formed, holder letter P configured");
        assertTrue(md.panProblem("AAAXA1234A") != null, "holder letter X is not configured");
        assertTrue(md.panProblem("TESTPAN01") != null);
        assertTrue(md.panProblem("aaapa1234a") != null, "capitals only");
        assertTrue(md.panProblem(null) != null);
        assertTrue(svc(env, new Cfg()).panProblem("AAAPA1234A") != null, "no holder letters configured: nothing validates");
        assertTrue(new MasterDataService(env.mdStore, env.numbering, env.audit, env.clock).panProblem("AAAPA1234A") != null, "no configuration object at all: fail closed");
    }

    @Test void offByDefaultNothingIsCheckedOrWarned() {
        TestEnv env = new TestEnv();
        MasterDataService md = svc(env, new Cfg());
        md.createPartner(bp("garbage", "IN"), "u");
        assertTrue(md.checkTaxId("garbage", "IN").ok());
        assertEquals(0, env.audit.events.stream().filter(e -> e.action().equals("BP_TAXID_WARNING")).count());
    }

    @Test void enabledNotBlockingWarnsInTheAuditTrailAndSaves() {
        TestEnv env = new TestEnv();
        Cfg cfg = new Cfg(); cfg.v.put("a15.validation.enabled", true); cfg.v.put("a15.gstin.state_codes", List.copyOf(STATES)); cfg.v.put("a15.pan.holder_letters", List.copyOf(HOLDERS));
        MasterDataService md = svc(env, cfg);
        md.createPartner(bp("27AAPFU0939F1ZA", "IN"), "u");
        assertEquals(1, env.audit.events.stream().filter(e -> e.action().equals("BP_TAXID_WARNING")).count());
        assertTrue(md.checkTaxId("27AAPFU0939F1ZV", "IN").ok());
        assertTrue(md.checkTaxId("whatever", "US").ok(), "a foreign partner's ID is not an Indian ID");
    }

    @Test void blockingRefusesNewAndChangedButOnlyWarnsForALegacyRecord() {
        TestEnv env = new TestEnv();
        Cfg cfg = new Cfg(); cfg.v.put("a15.validation.enabled", true); cfg.v.put("a15.gstin.state_codes", List.copyOf(STATES)); cfg.v.put("a15.pan.holder_letters", List.copyOf(HOLDERS));
        String legacy = md0(env).createPartner(bp("OLD-TAX-1", "IN"), "u").number();      // saved while the check was off
        cfg.v.put("a15.validation.blocking", true);
        MasterDataService md = svc(env, cfg);
        assertThrows(PlatformException.Invalid.class, () -> md.createPartner(bp("27AAPFU0939F1ZA", "IN"), "u"));
        assertEquals(1, md.partners(null, null, null).size(), "the refused partner was not stored");
        md.createPartner(bp("27AAPFU0939F1ZV", "IN"), "u");
        var cur = md.partner(legacy);
        md.updatePartner(legacy, new MasterDataService.PartnerRequest("ORGANISATION", "Acme renamed", "OLD-TAX-1", "IN", null, null, null, null, List.of("CUSTOMER"), null, cur.version()), "u");
        assertEquals("Acme renamed", md.partner(legacy).name(), "unchanged legacy ID: saved with a warning");
        assertTrue(env.audit.events.stream().anyMatch(e -> e.action().equals("BP_TAXID_WARNING") && e.objectId().equals(legacy)));
        assertThrows(PlatformException.Invalid.class, () -> md.updatePartner(legacy, new MasterDataService.PartnerRequest("ORGANISATION", "Acme renamed", "NEW-BAD-ID", "IN", null, null, null, null, List.of("CUSTOMER"), null, md.partner(legacy).version()), "u"));
        assertFalse(md.partnerTaxIdStatus(legacy).ok());
    }

    private MasterDataService md0(TestEnv env) { return svc(env, new Cfg()); }
}
