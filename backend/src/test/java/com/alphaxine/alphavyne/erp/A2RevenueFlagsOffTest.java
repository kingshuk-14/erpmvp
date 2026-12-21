package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-1301 with every flag off: the ledger is identical to the ledger of an environment without the feature, and every new entry point refuses. */
class A2RevenueFlagsOffTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    /** The same business in either environment: a project, an advance invoice, a stage invoice. */
    static void business(A1Env e) {
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, m("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        String customer = e.partner("CUSTOMER");
        Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", "Portal", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer), List.of(m("wbs", "1", "name", "Works")));
        p = e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 20), "INR", customer, 250_000L, 45_000L, p.number(), null, "STAGE", null, "demo"), e.user);
        e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 28), "INR", customer, 100_000L, 18_000L, p.number(), null, "STAGE", null, "demo"), e.user);
    }

    @Test void theLedgerIsIdenticalWithTheFlagsOffAndEveryNewEntryPointRefuses() {
        FiEnvHolder plain = FiEnvHolder.plain(), rev = FiEnvHolder.rev();
        business(plain.e); business(rev.e);
        RevEnv e = (RevEnv) rev.e;
        // every attempt to use the feature is refused and leaves no trace
        String customer = e.partner("CUSTOMER");
        assertThrows(PlatformException.Conflict.class, () -> e.create("sd", SdRevenue.SVCINV, m("companyCode", "1000", "customer", customer, "docDate", "2026-11-30", "currency", "INR"), List.of(m("description", "x", "amount", 1L))));
        assertThrows(PlatformException.Conflict.class, () -> e.create("ps", PsRevenue.BILLRUN, m("companyCode", "1000", "runDate", "2026-11-30", "periodFrom", "2026-11-01", "periodTo", "2026-11-30"), List.of()));
        Doc ra = e.create("ps", PsRevenue.RARUN, m("companyCode", "1000", "periodStart", "2026-11-01", "periodEnd", "2026-11-30"), List.of());
        assertThrows(PlatformException.Conflict.class, () -> e.act("ps", PsRevenue.RARUN, ra, "calculate", Map.of()));
        assertThrows(PlatformException.Conflict.class, () -> e.create("sd", SdRevenue.BILLREQ, m("companyCode", "1000", "customer", customer, "requestType", "CREDIT", "docDate", "2026-12-01", "currency", "INR", "refType", "NONE", "reason", "x"), List.of(m("description", "x", "amount", 1L))));
        assertFalse(e.p.config().bool(FiRevenue.CFG_ENABLED, "1000"));
        assertFalse(e.p.config().bool(FiRevenue.CFG_METHOD_SIGNED, "1000"));
        assertEquals(plain.e.ledgerChain.get(), rev.e.ledgerChain.get(), "entries, hashes and totals are equal");
        assertEquals(plain.e.ledgerHead.get(), rev.e.ledgerHead.get());
        assertEquals(plain.e.ledgerNet.getAsLong(), rev.e.ledgerNet.getAsLong());
        assertEquals(plain.e.fiEnv.store.entries("1000"), rev.e.fiEnv.store.entries("1000"));
        assertTrue(rev.e.fiEnv.ledger.verifyChain("1000").ok());
    }

    /** Tiny holder so both environments are built the same way. */
    record FiEnvHolder(A1Env e) {
        static FiEnvHolder plain() { return new FiEnvHolder(A1Env.inMemory()); }
        static FiEnvHolder rev() { return new FiEnvHolder(RevEnv.inMemory()); }
    }
}
