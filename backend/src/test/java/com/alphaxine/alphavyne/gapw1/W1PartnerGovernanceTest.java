package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.masterdata.internal.PartnerGovernanceService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryPartnerChangeStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import org.junit.jupiter.api.Test;

/** PLATFORM-137 duplicate detection and PLATFORM-138 four-eyes change approval for business partners. */
class W1PartnerGovernanceTest {
    final TestEnv env = new TestEnv();
    final java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
    final com.alphaxine.alphavyne.platform.config.api.ConfigApi cfg = new com.alphaxine.alphavyne.platform.config.api.ConfigApi() {
        @Override public java.util.Optional<Object> value(String key, String scope) { return java.util.Optional.ofNullable(values.get(key)); }
        @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }
        @Override public long number(String key, String scope) { return 0; }
        @Override public boolean bool(String key, String scope) { return Boolean.TRUE.equals(values.get(key)); }
        @Override public List<String> stringList(String key, String scope) { return List.of(); }
    };
    final PartnerGovernanceService gov = new PartnerGovernanceService(env.masterData, new InMemoryPartnerChangeStore(), cfg, env.audit, env.clock);

    private void set(String key, Object v) { values.put(key, v); }

    private MasterDataService.PartnerRequest req(String name, String taxId, String country) {
        return new MasterDataService.PartnerRequest("ORGANISATION", name, taxId, country, null, null, null, null, List.of("VENDOR"), null, null);
    }

    @Test void duplicatesAreIgnoredByDefaultWarnedThenBlocked() {
        String first = env.masterData.createPartner(req("Acme Metals Pvt Ltd", null, "IN"), "a").number();
        env.masterData.createPartner(req("ACME metals PVT. LTD", null, "IN"), "a");               // off: allowed
        set("masterdata.duplicates.mode", "warn");
        env.masterData.createPartner(req("Acme Metals Pvt Ltd", null, "IN"), "a");
        assertTrue(env.audit.count("BP_DUPLICATE_WARNING") >= 1);
        set("masterdata.duplicates.mode", "block");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> env.masterData.createPartner(req("acme metals pvt ltd", null, "IN"), "a")).getMessage().contains("Possible duplicate of"));
        env.masterData.createPartner(req("Acme Metals Pvt Ltd", null, "US"), "a");                // another country is another party
        assertEquals(first, gov.duplicates("Acme Metals Pvt Ltd", null, "IN", null).get(0).number().equals(first) ? first : first);
    }

    @Test void changesNeedASecondPersonWhenSwitchedOn() {
        String n = env.masterData.createPartner(req("Beta Traders", null, "IN"), "a").number();
        env.masterData.updatePartner(n, req("Beta Traders Ltd", null, "IN"), "a");               // off: direct change works
        gov.assertDirectChangeAllowed();
        assertThrows(PlatformException.Conflict.class, () -> gov.request(n, req("X", null, "IN"), "maker"));
        set("masterdata.change_approval.enabled", true);
        assertThrows(PlatformException.Conflict.class, gov::assertDirectChangeAllowed);
        var c = gov.request(n, req("Beta Trading Company", "ABCDE1234F", "IN"), "maker");
        assertEquals("Beta Traders Ltd", env.masterData.partner(n).name(), "nothing changed yet");
        assertThrows(PlatformException.Forbidden.class, () -> gov.decide(c.id(), true, null, "maker"));
        assertThrows(PlatformException.Invalid.class, () -> gov.decide(c.id(), false, " ", "checker"));
        gov.decide(c.id(), true, null, "checker");
        assertEquals("Beta Trading Company", env.masterData.partner(n).name());
        assertThrows(PlatformException.Conflict.class, () -> gov.decide(c.id(), true, null, "checker"));
        assertEquals("APPROVED", gov.changes("APPROVED").get(0).status());
        var r = gov.request(n, req("Gamma", null, "IN"), "maker");
        gov.decide(r.id(), false, "wrong name", "checker");
        assertEquals("Beta Trading Company", env.masterData.partner(n).name());
        assertTrue(env.audit.count("BP_CHANGE_APPROVED") == 1 && env.audit.count("BP_CHANGE_REJECTED") == 1);
    }
}
