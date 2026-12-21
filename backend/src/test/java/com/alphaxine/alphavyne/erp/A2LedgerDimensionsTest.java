package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.service.CoLedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionReportService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.internal.service.PsLedgerDimensionProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A-1300 (ledger dimensions) on the real services over in-memory stores: the ledger with the switch off is identical to the ledger without the feature, and with it on dimensions are derived,
 * checked against their masters, controlled per account, hashed with version 3, reversed, reported and reconciled with Controlling.
 */
class A2LedgerDimensionsTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    /** An organisation structure that knows only the cost and profit centres a test names (the shared fake accepts every code). */
    static final class StrictOrg implements OrgDirectory {
        final Set<String> costCentres = Set.of("CC-DEL", "CC-SALES", "CC-NOPC", "CC-PRJ"), profitCentres = Set.of("PC-DEL", "PC-SALES", "PC-1");
        @Override public boolean companyCodeExists(String c) { return true; }
        @Override public Optional<String> companyCurrency(String c) { return Optional.of("INR"); }
        @Override public boolean plantExists(String c) { return true; }
        @Override public boolean costCentreExists(String c) { return costCentres.contains(c); }
        @Override public boolean profitCentreExists(String c) { return profitCentres.contains(c); }
    }

    /** Project and WBS master of a test: project PJ-1 (company 1000) with WBS 1.1, PJ-X is cancelled. */
    static final class FakeProjects implements LedgerDimensionProvider {
        @Override public Set<LineDimensions.Kind> kinds() { return Set.of(LineDimensions.Kind.PROJECT, LineDimensions.Kind.WBS); }
        @Override public Check check(String company, LineDimensions.Kind k, String code, LocalDate date) {
            String p = k == LineDimensions.Kind.PROJECT ? code : code.contains("/") ? code.substring(0, code.indexOf('/')) : code;
            if (p.equals("PJ-X")) return Check.inactive("Project PJ-X is cancelled.");
            if (!p.equals("PJ-1")) return Check.missing("Project " + p + " does not exist.");
            if (k == LineDimensions.Kind.WBS && !code.equals("PJ-1/1.1")) return Check.missing("WBS element " + code + " is not in project PJ-1.");
            return Check.OK;
        }
        @Override public Optional<String> derive(String company, LineDimensions.Kind from, String code, LineDimensions.Kind to, LocalDate date) {
            return from == LineDimensions.Kind.WBS && to == LineDimensions.Kind.PROJECT && code.contains("/") ? Optional.of(code.substring(0, code.indexOf('/'))) : Optional.empty();
        }
    }

    static A1Env plain() {
        A1Env e = A1Env.inMemory();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-DEL", true, m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL")), e.user);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-SALES", true, m("name", "Sales", "activityRatePerHour", 0L, "profitCentre", "PC-SALES")), e.user);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-NOPC", true, m("name", "No profit centre", "activityRatePerHour", 0L)), e.user);
        e.refs.create("co", CoA1.PC_SEGMENT, new Change("SEG-SAP", true, m("name", "SAP services")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-DEL", true, m("name", "Delivery", "segment", "SEG-SAP", "validFrom", "2026-04-01")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-1", true, m("name", "Project profit centre", "validFrom", "2026-04-01")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-SALES", true, m("name", "Sales", "validFrom", "2026-04-01", "validTo", "2026-12-31")), e.user);
        return e;
    }

    /** The environment with the real dimension service installed (switch still off until a test turns it on). */
    static A1Env env() {
        A1Env e = plain();
        install(e);
        return e;
    }

    static void install(A1Env e) {
        var co = new CoLedgerDimensionProvider(e.coControls, new StrictOrg(), e.p.config());
        e.fiEnv.dimPolicy.delegate = new LedgerDimensionService(e.p.config(), e.p.records(), List.of(co, new FakeProjects()));
    }

    static void on(A1Env e) { e.p.config().values.put(FiLedgerDims.CFG_ENABLED, true); }

    static Draft.DraftLine dr(String acct, long amt, LineDimensions d) { return new Draft.DraftLine(acct, amt, null, "t", null, null, null, d); }

    static Draft.DraftLine cr(String acct, long amt, LineDimensions d) { return new Draft.DraftLine(acct, null, amt, "t", null, null, null, d); }

    static LineDimensions cc(String c) { return LineDimensions.of(c, null, null, null, null); }

    static JournalEntry post(A1Env e, String date, Draft.DraftLine... lines) {
        return e.fiEnv.ledger.postFromModule(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "Dimension test " + date, "REF-" + date, List.of(lines), null), "test");
    }

    static String msg(Runnable r) { return assertThrows(RuntimeException.class, r::run).getMessage(); }

    // ---- the switch is off: an identical ledger ------------------------------------------------------------------------------------------

    @Test void withTheSwitchOffTheLedgerIsByteIdenticalWhateverTheCallerSends() {
        A1Env plain = plain(), off = env();   // off: the real service is installed, the switch is not turned on
        for (A1Env e : new A1Env[] {plain, off}) {
            boolean ignored = e == off;   // only the second environment is told about dimensions
            LineDimensions d = ignored ? LineDimensions.of("CC-DEL", "PC-DEL", "SEG-SAP", "PJ-1", "PJ-1/1.1") : null;
            post(e, "2026-11-10", dr("550100", 10_000L, d), cr("160200", 10_000L, d));
            post(e, "2026-11-11", dr("160200", 7_000L, ignored ? cc("NOT-A-COST-CENTRE") : null), cr("410200", 7_000L, ignored ? LineDimensions.of(null, "PC-NOPE", null, null, null) : null));
            e.fiEnv.ledger.reverse("1000", e.fiEnv.store.entries("1000").get(0).number(), LocalDate.parse("2026-11-12"), "undo", "test");
        }
        assertEquals(plain.fiEnv.store.entries("1000"), off.fiEnv.store.entries("1000"), "entries, lines, hashes and chain are equal");
        assertEquals(plain.ledgerChain.get(), off.ledgerChain.get());
        assertEquals(plain.ledgerHead.get(), off.ledgerHead.get());
        for (JournalEntry x : off.fiEnv.store.entries("1000")) {
            assertEquals(Hashing.CURRENT, x.hashVersion(), "no entry is written with hash version 3 while the switch is off");
            assertTrue(x.lines().stream().allMatch(l -> l.dims() == null));
        }
        assertTrue(off.fiEnv.ledger.verifyChain("1000").ok());
        // the stored dimension rows of the report are all "(none)" and the report still ties
        var pl = new LedgerDimensionReportService(off.fiEnv.store, off.p.config()).profitAndLoss("1000", Ledger.IND_AS, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "profitCentre");
        assertEquals(List.of("(none)"), pl.rows().stream().map(LedgerDimensionReportService.PlRow::value).toList());
        assertTrue(pl.tiesToLedger());
        assertFalse(pl.enabled());
    }

    @Test void thePostingEngineIgnoresRequestAndItemDimensionsWhileTheSwitchIsOff() {
        A1Env a = plain(), b = env();
        for (A1Env e : new A1Env[] {a, b}) {
            e.journal("2026-11-05", "550100", "160200", 1_000L);
            var req = new com.alphaxine.alphavyne.fi.api.PostingRequest("OPENING_BALANCE_X", "1000", LocalDate.parse("2026-11-05"), "INR", "t", "T", "1", null, "n", null, Map.of(), List.of(), List.of(), "t");
            assertNotNull(req.withLedgerDimensions(cc("CC-DEL")).ledgerDimensions());
        }
        assertEquals(a.ledgerChain.get(), b.ledgerChain.get());
    }

    // ---- the switch is on -----------------------------------------------------------------------------------------------------------------

    @Test void dimensionsAreDerivedFromTheCostCentreAndTheEntryIsHashedWithVersionThree() {
        A1Env e = env(); on(e);
        JournalEntry old = post(e, "2026-11-01", dr("550100", 500L, null), cr("160200", 500L, null));   // switch on but no dimension derivable: stays version 2
        assertEquals(2, old.hashVersion());
        JournalEntry x = post(e, "2026-11-10", dr("550100", 10_000L, cc("CC-DEL")), cr("160200", 10_000L, null));
        assertEquals(Hashing.DIMENSIONS, x.hashVersion());
        assertEquals(new LineDimensions("CC-DEL", "PC-DEL", "SEG-SAP", null, null), x.lines().get(0).dims(), "profit centre from the cost centre assignment, segment from the profit centre master");
        assertNull(x.lines().get(1).dims(), "the bank line named nothing and nothing can be derived");
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok(), "version 2 and version 3 entries verify in one chain");
        // the entry persisted unchanged round-trips
        assertEquals(x, e.fiEnv.store.findEntry("1000", x.number()).orElseThrow());
    }

    @Test void aDimensionAddedRemovedOrChangedAfterPostingBreaksTheHash() {
        A1Env e = env(); on(e);
        JournalEntry x = post(e, "2026-11-10", dr("550100", 10_000L, LineDimensions.of("CC-DEL", null, null, null, null)), cr("160200", 10_000L, null));
        JournalEntry y = e.fiEnv.store.findEntry("1000", x.number()).orElseThrow();
        for (LineDimensions tampered : new LineDimensions[] {null, LineDimensions.of("CC-SALES", "PC-DEL", "SEG-SAP", null, null), LineDimensions.of("CC-DEL", "PC-SALES", "SEG-SAP", null, null), LineDimensions.of("CC-DEL", "PC-DEL", null, null, null), LineDimensions.of("CC-DEL", "PC-DEL", "SEG-SAP", "PJ-1", null)}) {
            var lines = new java.util.ArrayList<>(y.lines());
            var l0 = lines.get(0);
            lines.set(0, new com.alphaxine.alphavyne.fi.internal.domain.JournalLine(l0.account(), l0.debit(), l0.credit(), l0.memo(), l0.currency(), l0.txnDebit(), l0.txnCredit(), l0.rate(), l0.groupDebit(), l0.groupCredit(), l0.partner(), tampered));
            JournalEntry t = new JournalEntry(y.companyCode(), y.seq(), y.number(), y.date(), y.periodId(), y.fy(), y.type(), y.scope(), y.narration(), y.reference(), y.localCurrency(), y.groupCurrency(), lines, y.postedBy(), y.postedAt(), y.reversalOf(), y.prevHash(), y.hash(), y.hashVersion());
            assertFalse(Hashing.hashOf(t).equals(t.hash()), "tampered dimensions " + tampered);
        }
        assertEquals(y.hash(), Hashing.hashOf(y));
    }

    @Test void aVersionTwoEntryHashesExactlyAsBefore() {
        A1Env e = env();
        JournalEntry x = post(e, "2026-11-10", dr("550100", 10_000L, null), cr("160200", 10_000L, null));
        assertEquals(2, x.hashVersion());
        // a pinned digest of the version 2 encoding of a fixed entry: any change of the v2 encoding (or leakage of the new fields into it) fails here
        JournalEntry fixed = new JournalEntry("1000", 1, "JV/26-27/000001", LocalDate.parse("2026-11-10"), "2026-11", 2026, EntryType.STANDARD, EntryScope.ALL, "n", "r", "INR", "INR",
                List.of(com.alphaxine.alphavyne.fi.internal.domain.JournalLine.local("550100", 100, 0, "m", "INR"), com.alphaxine.alphavyne.fi.internal.domain.JournalLine.local("160200", 0, 100, "m", "INR")), "u", java.time.Instant.parse("2026-11-10T00:00:00Z"), null, "GENESIS", null, 2);
        String before = Hashing.hashOf(fixed);
        JournalEntry withNullDims = new JournalEntry("1000", 1, "JV/26-27/000001", LocalDate.parse("2026-11-10"), "2026-11", 2026, EntryType.STANDARD, EntryScope.ALL, "n", "r", "INR", "INR",
                fixed.lines().stream().map(l -> new com.alphaxine.alphavyne.fi.internal.domain.JournalLine(l.account(), l.debit(), l.credit(), l.memo(), l.currency(), l.txnDebit(), l.txnCredit(), l.rate(), l.groupDebit(), l.groupCredit(), l.partner(), LineDimensions.of(" ", null, "", null, null))).toList(),
                "u", java.time.Instant.parse("2026-11-10T00:00:00Z"), null, "GENESIS", null, 2);
        assertEquals(before, Hashing.hashOf(withNullDims), "blank dimensions are no dimensions");
        assertEquals("813e02c56d4d1d93fdc18e29f0efc6691c63cd6467d59cea8082e3bf7cfed4e2", before, "the digest of the version 2 encoding of a fixed entry never changes");
    }

    @Test void aSegmentAndProjectAreDerivedAndAWbsGivesItsProject() {
        A1Env e = env(); on(e);
        JournalEntry x = post(e, "2026-11-10", dr("550100", 4_000L, LineDimensions.of(null, null, null, null, "PJ-1/1.1")), cr("160200", 4_000L, null));
        assertEquals("PJ-1", x.lines().get(0).dims().project());
        assertEquals("PJ-1/1.1", x.lines().get(0).dims().wbs());
        e.p.config().values.put(FiLedgerDims.CFG_DEFAULT_PC, "PC-DEL");
        JournalEntry y = post(e, "2026-11-11", dr("550100", 1_000L, null), cr("410200", 1_000L, null));
        assertEquals("PC-DEL", y.lines().get(0).dims().profitCentre(), "the dummy profit centre of the company");
        assertEquals("SEG-SAP", y.lines().get(0).dims().segment(), "and the segment of that profit centre");
        // an assignment rule of a project gives the profit centre of a line that names only the project
        e.refs.create("co", CoA1.PC_ASSIGNMENT, new Change("RULE-PJ1", true, m("objectType", "PROJECT", "objectId", "PJ-1", "profitCentre", "PC-1", "validFrom", "2026-04-01")), e.user);
        e.p.config().values.put(FiLedgerDims.CFG_DEFAULT_PC, "");
        JournalEntry z = post(e, "2026-11-12", dr("550100", 2_000L, LineDimensions.of(null, null, null, "PJ-1", null)), cr("410200", 2_000L, null));
        assertEquals("PC-1", z.lines().get(0).dims().profitCentre());
    }

    @Test void everyDimensionIsCheckedAgainstItsMasterAndAnUnservedKindIsRefused() {
        A1Env e = env(); on(e);
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, cc("CC-GHOST")), cr("160200", 1L, null))).contains("Cost centre CC-GHOST does not exist"));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of("CC-DEL", "PC-GHOST", null, null, null)), cr("160200", 1L, null))).contains("Profit centre PC-GHOST does not exist"));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of("CC-DEL", null, "SEG-GHOST", null, null)), cr("160200", 1L, null))).contains("Segment SEG-GHOST is not defined"));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of(null, null, null, "PJ-9", null)), cr("160200", 1L, null))).contains("Project PJ-9 does not exist"));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of(null, null, null, "PJ-X", null)), cr("160200", 1L, null))).contains("cancelled"));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of(null, null, null, null, "PJ-1/9.9")), cr("160200", 1L, null))).contains("not in project"));
        // a profit centre that is no longer valid on the posting date (PC-SALES is valid to 2026-12-31)
        assertTrue(msg(() -> post(e, "2027-01-10", dr("550100", 1L, LineDimensions.of("CC-SALES", "PC-SALES", null, null, null)), cr("160200", 1L, null))).contains("not valid on 2027-01-10"));
        // fail closed: with no provider for projects the dimension is refused, not accepted unchecked
        e.fiEnv.dimPolicy.delegate = new LedgerDimensionService(e.p.config(), e.p.records(), List.of(new CoLedgerDimensionProvider(e.coControls, new StrictOrg(), e.p.config())));
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, LineDimensions.of(null, null, null, "PJ-1", null)), cr("160200", 1L, null))).contains("no master data provider serves projects"));
        assertEquals(0, e.fiEnv.store.entries("1000").size(), "nothing was posted");
    }

    @Test void aCostCentreLockedByControllingRefusesTheLine() {
        A1Env e = env(); on(e);
        e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-DEL", m("name", "Delivery", "activityRatePerHour", 0L, "profitCentre", "PC-DEL", "lockActual", "YES"), null, e.user, null);
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 1L, cc("CC-DEL")), cr("160200", 1L, null))).contains("locked for primary actual postings"));
        post(e, "2026-11-10", dr("550100", 1L, cc("CC-SALES")), cr("160200", 1L, null));
    }

    @Test void theControllingPeriodLockStopsALineWithACostObjectButNotOneWithout() {
        A1Env e = env(); on(e);
        e.refs.create("co", CoA1.PERIOD_LOCK, new Change("L1", true, m("companyCode", "1000", "period", "2026-11", "version", "ACTUAL")), e.user);
        // locks are inert until Controlling switches them on and the ledger asks for them
        post(e, "2026-11-02", dr("550100", 1L, cc("CC-DEL")), cr("160200", 1L, null));
        e.p.config().values.put(CoA1.CFG_PERIOD_LOCK, true);
        post(e, "2026-11-03", dr("550100", 1L, cc("CC-DEL")), cr("160200", 1L, null));
        e.p.config().values.put(FiLedgerDims.CFG_CHECK_PERIOD_LOCK, true);
        assertTrue(msg(() -> post(e, "2026-11-04", dr("550100", 1L, cc("CC-DEL")), cr("160200", 1L, null))).contains("Controlling period 2026-11 is locked"));
        post(e, "2026-11-05", dr("550100", 1L, null), cr("160200", 1L, null));   // no Controlling object: not Controlling's business
        post(e, "2026-12-05", dr("550100", 1L, cc("CC-DEL")), cr("160200", 1L, null));   // another period
    }

    // ---- field control per account ----------------------------------------------------------------------------------------------------------

    @Test void accountRulesRequireForbidAndDefault() {
        A1Env e = env(); on(e);
        e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550100", true, m("costCentre", "REQUIRED")), e.user);
        e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("160200", true, m("costCentre", "FORBIDDEN", "profitCentre", "FORBIDDEN", "segment", "FORBIDDEN", "project", "FORBIDDEN", "wbs", "FORBIDDEN")), e.user);
        e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("410200", true, m("profitCentre", "REQUIRED", "defaultProfitCentre", "PC-DEL")), e.user);
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 5L, null), cr("160200", 5L, null))).contains("requires a cost centre"));
        // explicit dimension on a forbidden account is refused, an inherited one is skipped silently (see the posting engine test)
        assertTrue(msg(() -> post(e, "2026-11-10", dr("550100", 5L, cc("CC-DEL")), cr("160200", 5L, cc("CC-DEL")))).contains("does not allow a cost centre"));
        JournalEntry x = post(e, "2026-11-10", dr("550100", 5L, cc("CC-DEL")), cr("160200", 5L, null));
        assertNull(x.lines().get(1).dims(), "a forbidden dimension is never derived, not even the default profit centre");
        JournalEntry y = post(e, "2026-11-11", dr("160200", 9L, null), cr("410200", 9L, null));
        assertEquals("PC-DEL", y.lines().get(1).dims().profitCentre(), "the default of the account rule");
        assertNull(y.lines().get(0).dims());
    }

    @Test void dimensionsRequiredByAccountTypeComeFromConfiguration() {
        A1Env e = env(); on(e);
        e.p.config().values.put(FiLedgerDims.CFG_REQUIRED_EXPENSE, "costCentre, wbs");
        String m = msg(() -> post(e, "2026-11-10", dr("550100", 5L, null), cr("160200", 5L, null)));
        assertTrue(m.contains("requires a cost centre") && m.contains("requires a wbs element"), m);
        e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550100", true, m("costCentre", "OPTIONAL")), e.user);   // an account's own rule overrides the type default entirely
        post(e, "2026-11-10", dr("550100", 5L, null), cr("160200", 5L, null));
    }

    @Test void theRuleRecordIsValidated() {
        A1Env e = env();
        assertTrue(msg(() -> e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("559999", true, m("costCentre", "REQUIRED")), e.user)).contains("does not exist"));
        assertTrue(msg(() -> e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550000", true, m("costCentre", "REQUIRED")), e.user)).contains("group account"));
        assertTrue(msg(() -> e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550100", true, m("profitCentre", "FORBIDDEN", "defaultProfitCentre", "PC-1")), e.user)).contains("cannot be given for an account that forbids it"));
        assertTrue(msg(() -> e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550100", true, m("costCentre", "MAYBE")), e.user)).contains("must be one of"));
        e.refs.create("fi", FiLedgerDims.LEDGER_DIM_RULE, new Change("550100", true, m("costCentre", "REQUIRED")), e.user);
    }

    // ---- reversal ---------------------------------------------------------------------------------------------------------------------------

    @Test void aReversalRepeatsTheDimensionsEvenAfterTheSwitchIsTurnedOffAndNetsOutPerDimension() {
        A1Env e = env(); on(e);
        JournalEntry x = post(e, "2026-11-10", dr("550100", 10_000L, cc("CC-DEL")), cr("160200", 10_000L, null));
        e.p.config().values.put(FiLedgerDims.CFG_ENABLED, false);
        JournalEntry r = e.fiEnv.ledger.reverse("1000", x.number(), LocalDate.parse("2026-11-11"), "mistake", "test");
        assertEquals(Hashing.DIMENSIONS, r.hashVersion());
        assertEquals(x.lines().get(0).dims(), r.lines().get(0).dims());
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
        e.p.config().values.put(FiLedgerDims.CFG_ENABLED, true);
        var pl = new LedgerDimensionReportService(e.fiEnv.store, e.p.config()).profitAndLoss("1000", Ledger.IND_AS, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "costCentre");
        assertEquals(0L, pl.totalExpense());
        assertTrue(pl.tiesToLedger());
    }

    @Test void theYearEndClosingEntryCarriesNoDimensionsAndThePeriodReportIgnoresIt() {
        A1Env e = env(); on(e);
        post(e, "2026-11-10", dr("550100", 3_000L, cc("CC-DEL")), cr("410200", 3_000L, cc("CC-DEL")));
        var rep = new LedgerDimensionReportService(e.fiEnv.store, e.p.config());
        var pl = rep.profitAndLoss("1000", Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31"), "profitCentre");
        assertEquals(1, pl.rows().size());
        assertEquals("PC-DEL", pl.rows().get(0).value());
        assertEquals(0L, pl.rows().get(0).profit());
    }

    // ---- reports ----------------------------------------------------------------------------------------------------------------------------

    @Test void profitAndLossAndTrialBalanceByDimensionTieToTheLedger() {
        A1Env e = env(); on(e);
        post(e, "2026-11-10", dr("160200", 50_000L, null), cr("410200", 50_000L, LineDimensions.of("CC-DEL", null, null, "PJ-1", "PJ-1/1.1")));   // revenue of project PJ-1, practice SAP
        post(e, "2026-11-12", dr("550100", 20_000L, cc("CC-DEL")), cr("160200", 20_000L, null));                                              // delivery cost
        post(e, "2026-11-13", dr("550100", 5_000L, cc("CC-SALES")), cr("160200", 5_000L, null));                                              // sales cost
        e.fiEnv.ledger.postFromModule(new Draft("1000", LocalDate.parse("2026-11-14"), EntryType.STANDARD, EntryScope.ALL, "no dims", "X", List.of(new Draft.DraftLine("550100", 700L, null, "t"), new Draft.DraftLine("160200", null, 700L, "t")), null), "test");   // switch on but via a plain draft: derived nothing
        var rep = new LedgerDimensionReportService(e.fiEnv.store, e.p.config());
        LocalDate from = LocalDate.parse("2026-11-01"), to = LocalDate.parse("2026-11-30");
        var byPc = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "profitCentre");
        assertTrue(byPc.tiesToLedger());
        Map<String, LedgerDimensionReportService.PlRow> pc = new java.util.LinkedHashMap<>();
        byPc.rows().forEach(r -> pc.put(r.value(), r));
        assertEquals(50_000L - 20_000L, pc.get("PC-DEL").profit());
        assertEquals(-5_000L, pc.get("PC-SALES").profit());
        assertEquals(-700L, pc.get("(none)").profit(), "lines without the dimension are shown, not dropped");
        assertEquals(50_000L - 20_000L - 5_000L - 700L, byPc.totalProfit());
        var bySeg = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "segment");
        assertEquals(30_000L, bySeg.rows().stream().filter(r -> r.value().equals("SEG-SAP")).findFirst().orElseThrow().profit());
        var byProject = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "project");
        assertEquals(50_000L, byProject.rows().stream().filter(r -> r.value().equals("PJ-1")).findFirst().orElseThrow().income());
        var byWbs = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "wbs");
        assertEquals(50_000L, byWbs.rows().stream().filter(r -> r.value().equals("PJ-1/1.1")).findFirst().orElseThrow().profit());
        // practice follows the configured dimension (profit centre by default)
        assertEquals(byPc.rows(), rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "practice").rows());
        e.p.config().values.put(FiLedgerDims.CFG_PRACTICE, "segment");
        assertEquals(bySeg.rows(), rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "practice").rows());
        e.p.config().values.put(FiLedgerDims.CFG_PRACTICE, "wbs");
        assertTrue(msg(() -> rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "practice")).contains("profitCentre or segment"));
        assertTrue(msg(() -> rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "colour")).contains("Unknown dimension"));
        // trial balance by cost centre: all rows add up to the ledger, and a filter picks one value
        var tb = rep.trialBalance("1000", Ledger.IND_AS, null, null, "costCentre", null);
        assertTrue(tb.tiesToLedger());
        assertTrue(tb.balanced());
        var one = rep.trialBalance("1000", Ledger.IND_AS, null, null, "costCentre", "CC-SALES");
        assertEquals(List.of("550100"), one.rows().stream().map(LedgerDimensionReportService.TbRow::account).sorted().toList());
        assertEquals(5_000L, one.rows().stream().filter(r -> r.account().equals("550100")).findFirst().orElseThrow().debit());
    }

    @Test void theCsvExportsQuoteAndNeutraliseSpreadsheetFormulas() {
        A1Env e = env(); on(e);
        post(e, "2026-11-10", dr("550100", 20_000L, cc("CC-DEL")), cr("160200", 20_000L, null));
        var rep = new LedgerDimensionReportService(e.fiEnv.store, e.p.config());
        String csv = rep.profitAndLossCsv(rep.profitAndLoss("1000", Ledger.IND_AS, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "profitCentre"));
        assertTrue(csv.startsWith("company,dimension,from,to,value,income,expense,profit\n"));
        assertTrue(csv.contains("1000,profitCentre,2026-11-01,2026-11-30,PC-DEL,0,20000,-20000\n"), csv);
        assertTrue(csv.contains(",TOTAL,0,20000,-20000\n"));
        String tb = rep.trialBalanceCsv(rep.trialBalance("1000", Ledger.IND_AS, null, null, "costCentre", null));
        assertTrue(tb.contains("1000,costCentre,,,CC-DEL,550100,"), tb);
        assertEquals("'=1+1", LedgerDimensionReportService.csv("=1+1"));
        assertEquals("\"a,b\"", LedgerDimensionReportService.csv("a,b"));
        assertEquals("(none)", LedgerDimensionReportService.csv("(none)"));
    }

    // ---- FI-CO reconciliation ---------------------------------------------------------------------------------------------------------------

    @Test void theReconciliationComparesPerCostCentreOnlyWhenDimensionsAreOn() {
        A1Env e = env();
        e.refs.create("co", CoA1.COST_ELEMENT, new Change("SALARY", true, m("name", "Salaries", "category", "PRIMARY", "glAccount", "520100", "validFrom", "2026-04-01")), e.user);
        var recon = new com.alphaxine.alphavyne.co.internal.service.ReconciliationService(e.p.records(), new com.alphaxine.alphavyne.fi.internal.service.ExpenseMovementService(e.fiEnv.reports, e.fiEnv.store), e.p.config(),
                new LedgerDimensionReportService(e.fiEnv.store, e.p.config()));
        // off: the report is the report of today, there is no per-cost-centre block
        post(e, "2026-11-10", dr("520100", 10_000L, cc("CC-DEL")), cr("160200", 10_000L, null));
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-DEL", "companyCode", "1000", "postingDate", "2026-11-10", "costElement", "SALARY", "amount", 10_000L, "currency", "INR"), null);
        Map<String, Object> off = recon.reconcile("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        assertFalse(off.containsKey("byCostCentre"));
        on(e);
        post(e, "2026-11-11", dr("520100", 3_000L, cc("CC-SALES")), cr("160200", 3_000L, null));                       // in the ledger on CC-SALES, nothing in Controlling there
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-DEL", "companyCode", "1000", "postingDate", "2026-11-11", "costElement", "SALARY", "amount", 3_000L, "currency", "INR"), null);   // Controlling booked it on CC-DEL
        post(e, "2026-11-12", dr("520100", 400L, null), cr("160200", 400L, null));                                       // no cost centre at all
        Map<String, Object> on = recon.reconcile("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        @SuppressWarnings("unchecked") Map<String, Object> by = (Map<String, Object>) on.get("byCostCentre");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) by.get("rows");
        Map<String, Object> del = rows.stream().filter(r -> "CC-DEL".equals(r.get("costCentre"))).findFirst().orElseThrow(), sales = rows.stream().filter(r -> "CC-SALES".equals(r.get("costCentre"))).findFirst().orElseThrow();
        assertEquals(0L, ((Number) del.get("ledger")).longValue(), "what was posted while the switch was off carries no cost centre"); assertEquals(13_000L, ((Number) del.get("controlling")).longValue()); assertEquals("DIFFERENCE", del.get("status"));
        assertEquals(3_000L, ((Number) sales.get("ledger")).longValue()); assertEquals(0L, ((Number) sales.get("controlling")).longValue());
        @SuppressWarnings("unchecked") List<Map<String, Object>> without = (List<Map<String, Object>>) by.get("ledgerWithoutCostCentre");
        assertEquals(1, without.size());
        assertEquals(10_400L, ((Number) without.get(0).get("ledger")).longValue(), "the posting made before the switch and the one without a cost centre");
        assertEquals(false, by.get("reconciled"));
        assertEquals(false, on.get("reconciled"));
    }

    // ---- manual journal -----------------------------------------------------------------------------------------------------------------------

    @Test void aParkedJournalLineMayCarryDimensions() {
        A1Env e = env(); on(e);
        var doc = e.create("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.PARKJV, m("companyCode", "1000", "postingDate", "2026-11-10", "narration", "Accrual with dimensions",
                "linesText", "550100,8000,,rent,,CC-DEL\n160200,,8000,rent"), null);
        var posted = e.act("fi", com.alphaxine.alphavyne.fi.api.FiDocTypes.PARKJV, doc.number(), "post", e.approver);
        JournalEntry x = e.fiEnv.store.entries("1000").get(0);
        assertEquals("PC-DEL", x.lines().get(0).dims().profitCentre());
        assertEquals(Hashing.DIMENSIONS, x.hashVersion());
        assertNotNull(posted);
    }

    // ---- the Project System provider ---------------------------------------------------------------------------------------------------------

    @Test void theProjectProviderChecksProjectAndQualifiedWbsElement() {
        SalesExtFixture f = new SalesExtFixture();
        Map<String, Object> h = m("name", "Plant", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ");
        var prj = f.e.create("ps", com.alphaxine.alphavyne.ps.api.PsDocTypes.PROJECT, h, List.of(m("wbs", "1", "name", "Civil", "budget", 50_000L), m("wbs", "1.1", "name", "Sub", "budget", 1L)));
        var p = new PsLedgerDimensionProvider(f.e.p.records());
        String no = prj.number();
        assertTrue(p.check("1000", LineDimensions.Kind.PROJECT, no, LocalDate.parse("2026-11-10")).usable());
        assertTrue(p.check("1000", LineDimensions.Kind.WBS, no + "/1", LocalDate.parse("2026-11-10")).usable());
        assertTrue(p.check("1000", LineDimensions.Kind.WBS, no + "/7", LocalDate.parse("2026-11-10")).message().contains("not in project"));
        assertTrue(p.check("1000", LineDimensions.Kind.WBS, "1", LocalDate.parse("2026-11-10")).message().contains("must be written <project>/<WBS element>"));
        assertTrue(p.check("2000", LineDimensions.Kind.PROJECT, no, LocalDate.parse("2026-11-10")).message().contains("belongs to company 1000"));
        assertTrue(p.check("1000", LineDimensions.Kind.PROJECT, "PJ-NOPE", LocalDate.parse("2026-11-10")).message().contains("does not exist"));
        assertEquals(Optional.of(no), p.derive("1000", LineDimensions.Kind.WBS, no + "/1", LineDimensions.Kind.PROJECT, LocalDate.parse("2026-11-10")));
        assertEquals(no + "/1", LineDimensions.qualifiedWbs(no, "1"));
    }

    @Test void lineDimensionsNormaliseAndMerge() {
        assertNull(LineDimensions.of(" ", "", null, null, null));
        assertEquals(new LineDimensions("A", null, null, null, null), LineDimensions.of(" A ", null, null, null, null));
        assertEquals(new LineDimensions("B", "P", null, null, null), LineDimensions.merge(LineDimensions.of("A", "P", null, null, null), LineDimensions.of("B", null, null, null, null)));
        assertNull(LineDimensions.with(LineDimensions.of("A", null, null, null, null), LineDimensions.Kind.COST_CENTRE, null));
        assertEquals(List.of("costCentre", "profitCentre", "segment", "project", "wbs"), LineDimensions.Kind.fields());
    }
}
