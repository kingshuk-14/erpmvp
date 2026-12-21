package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataConfigKeys;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A-814: the migration importers' GSTIN and PAN tests ARE the WP-10 validator with the configured state codes and holder letters; the TAN rule stays local. */
class Wave9IdentifierUnifyTest {
    static final String GSTIN = "27AAPFU0939F1ZV";   // fictional, structurally valid

    private MasterDataService installed(P2pEnv.FakeConfig cfg) {
        TestEnv env = new TestEnv();
        return new MasterDataService(env.mdStore, env.numbering, env.audit, env.clock, cfg);
    }

    private P2pEnv.FakeConfig defaults() {
        P2pEnv.FakeConfig c = new P2pEnv.FakeConfig();
        for (var k : new MasterDataConfigKeys().keys()) c.values.put(k.key(), k.defaultValue());
        return c;
    }

    @Test void importersRejectWhatThePartnerFormRejectsWithTheConfiguredLists() {
        try {
            P2pEnv.FakeConfig cfg = defaults();
            installed(cfg);
            assertTrue(IdentifierChecks.usesConfiguredValidator());
            assertNull(IdentifierChecks.gstinProblem(GSTIN));
            assertNull(IdentifierChecks.panProblem("AAPFU0939F"));
            // a state code that is not on the list: the old local shape check accepted this shape, the unified check refuses it with the reason
            String badState = "50AAPFU0939F1Z" + com.alphaxine.alphavyne.platform.masterdata.internal.TaxIdCheck.checkChar("50AAPFU0939F1Z");
            assertTrue(IdentifierChecks.gstinProblem(badState).contains("State code 50"), IdentifierChecks.gstinProblem(badState));
            // holder letter not on the list (4th PAN character Z)
            String badHolder = "AAPZU0939F";
            assertTrue(IdentifierChecks.panProblem(badHolder).contains("holder type"), IdentifierChecks.panProblem(badHolder));
            assertTrue(IdentifierChecks.gstinProblem("27AAPFU0939F1ZX").contains("check character"));
            assertTrue(IdentifierChecks.gstinProblem("27aapfu0939f1zv").contains("capital"));
            assertTrue(IdentifierChecks.gstinProblem("27AAPFU0939F1Z").contains("not a GSTIN"));
            assertTrue(IdentifierChecks.gstinProblem("AAPFU0939F").contains("not a GSTIN"), "a PAN is not accepted where a GSTIN is required");
            assertTrue(IdentifierChecks.panProblem(GSTIN).contains("not a PAN"), "a GSTIN is not accepted where a PAN is required");
            assertNotNull(IdentifierChecks.gstinProblem(null));
            // the lists are configuration: removing a state code from configuration makes the importer refuse it too
            cfg.values.put(MasterDataConfigKeys.STATE_CODES, List.of("19"));
            assertTrue(IdentifierChecks.gstinProblem(GSTIN).contains("State code 27"));
            cfg.values.put(MasterDataConfigKeys.PAN_HOLDER_LETTERS, List.of("C"));
            assertTrue(IdentifierChecks.panProblem("AAPFU0939F").contains("holder type"));
        } finally { IdentifierChecks.configure(null); }
    }

    @Test void theImporterRejectsEvenWhenThePartnerFormSwitchIsOff() {
        try {
            P2pEnv.FakeConfig cfg = defaults();
            cfg.values.put(MasterDataConfigKeys.VALIDATION_ENABLED, false);
            installed(cfg);
            assertNotNull(IdentifierChecks.gstinProblem("27AAPFU0939F1ZX"), "bad rows are rejected loudly whatever the form switch says");
        } finally { IdentifierChecks.configure(null); }
    }

    /** Merge check (wave 9 integration): the TDS higher-rate path (A-720) asks TaxIdValidator.panProblem; the importers ask IdentifierChecks.panProblem. They must accept and refuse the same PANs, also when configuration changes. */
    @Test void theTdsPanCheckAndTheImporterPanCheckAgree() {
        try {
            P2pEnv.FakeConfig cfg = defaults();
            MasterDataService md = installed(cfg);
            String[] samples = {"AAPFU0939F", "AAPZU0939F", "aapfu0939f", "AAPFU0939", "AAPFU0939FF", GSTIN, "1234567890", "AAPFUA939F", " ", "AAAAA0000A"};
            for (int round = 0; round < 2; round++) {
                for (String v : samples) assertEquals(md.panProblem(v) == null, IdentifierChecks.panProblem(v) == null, "disagree on '" + v + "' with " + cfg.values.get(MasterDataConfigKeys.PAN_HOLDER_LETTERS));
                if (round == 0) { assertNull(md.panProblem("AAPFU0939F")); assertNotNull(md.panProblem("AAPZU0939F")); }
                cfg.values.put(MasterDataConfigKeys.PAN_HOLDER_LETTERS, List.of("C"));   // second round: P is no longer a permitted holder letter
            }
            assertNotNull(md.panProblem("AAPFU0939F"), "after the list changes both refuse");
            cfg.values.put(MasterDataConfigKeys.PAN_HOLDER_LETTERS, List.of());
            assertNotNull(md.panProblem("AAPFU0939F"), "no holder letters configured: fails closed (the TDS path then uses the higher rate)");
        } finally { IdentifierChecks.configure(null); }
    }

    @Test void tanKeepsItsLocalRuleAndWithoutAValidatorTheShapeChecksStillRun() {
        IdentifierChecks.configure(null);
        assertFalse(IdentifierChecks.usesConfiguredValidator());
        assertNull(IdentifierChecks.tanProblem("MUMA12345B"));
        assertNotNull(IdentifierChecks.tanProblem("AAPFU0939F"));
        assertNotNull(IdentifierChecks.gstinProblem("27AAPFU0939F1ZX"), "fail closed: shape checks only, never 'accept everything'");
        assertEquals("AAPFU0939F", IdentifierChecks.panOfGstin(GSTIN));
    }

    @Test void theBusinessPartnerImporterIsTheOnlyCallerInPlatformAndTdsPartyInFiAndBothGoThroughIdentifierChecks() throws Exception {
        // A-787: the partner-entry scope is unchanged: the master-data check is not called from invoice entry or employee PAN
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java");
        try (var s = java.nio.file.Files.walk(root)) {
            List<String> users = s.filter(p -> p.toString().endsWith(".java")).filter(p -> {
                try { String t = java.nio.file.Files.readString(p); return t.contains("checkTaxId(") || t.contains("partnerTaxIdStatus("); } catch (java.io.IOException e) { return false; }
            }).map(p -> p.getFileName().toString()).sorted().toList();
            assertEquals(List.of("MasterDataController.java", "MasterDataService.java"), users, "A-787: the GSTIN/PAN check stays at partner entry only: " + users);
        }
    }
}
