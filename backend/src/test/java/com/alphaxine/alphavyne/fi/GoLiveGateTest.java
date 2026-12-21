package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunRequest;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunView;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.SignRequest;
import com.alphaxine.alphavyne.fi.internal.service.ConfigGoLiveGate;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A-812 go-live gate: nothing posts in a company code until the opening-balance reconciliation is signed off; a run with differences needs a second signer. Stand-in harness only. */
class GoLiveGateTest {
    private final AssetEnv a = new AssetEnv();
    private final FiEnv env = a.fi;
    private final InMemoryMigrationReconStore store = new InMemoryMigrationReconStore();
    private final MigrationReconService recon = new MigrationReconService(store, env.store, env.subStore, a.assets, env.masterData, env.audit, env.clock);
    private final LedgerService gated = new LedgerService(env.store, env.subStore, env.fx, env.masterData, env.clock, new ConfigGoLiveGate(a.config, store));
    private final Principal runner = TestEnv.principal("ruth.runner", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_RUN), Map.of());
    private final Principal first = TestEnv.principal("carl.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());
    private final Principal second = TestEnv.principal("sam.second", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE), Map.of());
    private final Principal secondWhoAlsoSigns = TestEnv.principal("carl.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF, FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE), Map.of());
    private final Principal noPermission = TestEnv.principal("nina.nobody", Set.of(FiMigrationPermissions.RECON_READ), Map.of());

    private static Draft journal(String type, long amount) {
        return new Draft("1000", LocalDate.parse("2026-05-02"), "OPENING".equals(type) ? EntryType.OPENING : EntryType.STANDARD, EntryScope.ALL, "t", "",
                List.of(new Draft.DraftLine("160200", amount, null, ""), new Draft.DraftLine("320100", null, amount, "")), null);
    }

    private static final String MATCHING = "legacyAccount,account,name,debit,credit\n1,160200,Bank,1.00,\n2,320100,Equity,,1.00\n";

    private RunView run(String tb) { return recon.run(new RunRequest("1000", "2026-05-31", tb, null, null), runner); }

    @Test void withTheGateOffTheLedgerIsIdenticalToTheLedgerWithoutAGate() {
        FiEnv other = new FiEnv().company("1000", "INR", null, 2026);
        a.config.values.put("fi.migration.go_live_gate", false);
        List<JournalEntry> x = new java.util.ArrayList<>(), y = new java.util.ArrayList<>();
        for (long amt : new long[] {100, 250, 7}) {
            x.add(gated.post(journal("STANDARD", amt), "u"));
            y.add(other.ledger.post(journal("STANDARD", amt), "u"));
        }
        for (int i = 0; i < x.size(); i++) {
            assertEquals(y.get(i).number(), x.get(i).number());
            assertEquals(y.get(i).hash(), x.get(i).hash(), "same chain hash, gate off vs no gate");
            assertEquals(y.get(i).lines(), x.get(i).lines());
        }
    }

    @Test void withTheGateOnPostingIsRefusedUntilTheRunIsSignedOffAndThenAccepted() {
        a.config.values.put("fi.migration.go_live_gate", true);
        gated.postFromModule(journal("OPENING", 100), "u");   // the opening position (exempt), 1.00 on each side
        LedgerException e = assertThrows(LedgerException.class, () -> gated.post(journal("STANDARD", 100), "u"));
        assertTrue(e.getMessage().contains("not live"), e.getMessage());
        assertThrows(LedgerException.class, () -> gated.postFromModule(journal("STANDARD", 100), "u"));
        assertEquals(1, env.store.entries("1000").size(), "only the opening document exists");
        // an open (unsigned) run does not open the gate
        RunView v = run(MATCHING);
        assertEquals(0, v.differences(), v.report().toString());
        assertThrows(LedgerException.class, () -> gated.post(journal("STANDARD", 100), "u"));
        recon.signOff(v.id(), new SignRequest(v.reportHash(), null), first);
        assertEquals(2L, gated.post(journal("STANDARD", 100), "u").seq());
    }

    @Test void openingDocumentsAreExemptSoTheOpeningPositionCanBeLoadedBeforeSignOff() {
        a.config.values.put("fi.migration.go_live_gate", true);
        assertEquals(1L, gated.postFromModule(journal("OPENING", 100), "u").seq());
    }

    @Test void aRunWithDifferencesNeedsTheWrittenExplanationAndASecondSignerBeforeTheGateOpens() {
        a.config.values.put("fi.migration.go_live_gate", true);
        gated.postFromModule(journal("OPENING", 100), "u");
        // the legacy file says 2.00; the ledger holds 1.00: a difference
        RunView v = run("legacyAccount,account,name,debit,credit\n1,160200,Bank,2.00,\n2,320100,Equity,,2.00\n");
        assertTrue(v.differences() > 0, v.report().toString());
        assertThrows(PlatformException.Invalid.class, () -> recon.signOff(v.id(), new SignRequest(v.reportHash(), "short"), first));   // written explanation
        RunView signed = recon.signOff(v.id(), new SignRequest(v.reportHash(), "Legacy bank balance accepted, see memo"), first);
        assertFalse(signed.goLiveReady());
        assertThrows(LedgerException.class, () -> gated.post(journal("STANDARD", 100), "u"));   // one signature is not enough
        // no single-person exception
        assertThrows(PlatformException.Forbidden.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "Second look, accepted"), noPermission));
        assertThrows(PlatformException.Forbidden.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "Second look, accepted"), secondWhoAlsoSigns), "the first signer cannot countersign");
        assertThrows(PlatformException.Forbidden.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "Second look, accepted"),
                TestEnv.principal("ruth.runner", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE), Map.of())), "the person who ran it cannot countersign");
        assertThrows(PlatformException.Invalid.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "ok"), second), "a written explanation is needed");
        assertThrows(PlatformException.Conflict.class, () -> recon.countersign(v.id(), new SignRequest("wrong-hash", "Second look, accepted"), second));
        RunView done = recon.countersign(v.id(), new SignRequest(v.reportHash(), "Second look, accepted"), second);
        assertTrue(done.goLiveReady());
        assertEquals("sam.second", done.secondSignedBy());
        assertEquals(2L, gated.post(journal("STANDARD", 100), "u").seq());
        assertThrows(PlatformException.Conflict.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "Again please, accepted"), second), "only once");
    }

    @Test void aRunWithoutDifferencesCannotBeCountersignedAndNeedsNoSecondSigner() {
        gated.postFromModule(journal("OPENING", 100), "u");
        RunView v = run(MATCHING);
        recon.signOff(v.id(), new SignRequest(v.reportHash(), null), first);
        assertThrows(PlatformException.Conflict.class, () -> recon.countersign(v.id(), new SignRequest(v.reportHash(), "Not needed here at all"), second));
        assertTrue(recon.get(v.id(), first).goLiveReady());
    }

    @Test void aMissingConfigurationValueFailsClosedOnlyWhenTheGateIsOnAndOutsideDevTheStartRefusesWhileItIsOff() {
        // default (no value) is off: dev and demo post freely
        assertEquals(1L, gated.post(journal("STANDARD", 5), "u").seq());
        assertTrue(DeploymentGuard.goLiveGateViolation(Set.of("dev"), List.of("*")) == null);
        assertTrue(DeploymentGuard.goLiveGateViolation(Set.of("prod"), List.of("1000")).contains("go_live_gate"));
        assertTrue(DeploymentGuard.goLiveGateViolation(Set.of("prod"), List.of()) == null);
    }
}
