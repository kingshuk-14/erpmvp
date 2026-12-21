package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-117 extension: leases that are exempt from recognition (short term, low value) with limits that are configuration. */
class FiW3LeaseExemptionTest {
    static Doc lease(FiW3Env e, Map<String, Object> more) {
        Map<String, Object> h = m("companyCode", "1000", "description", "Storage unit", "lessor", "L", "commencementDate", "2026-04-01", "termMonths", 6L, "frequency", "MONTHLY", "timing", "ARREARS", "paymentAmount", 10_000L, "currency", "INR", "exemption", "SHORT_TERM");
        h.putAll(more);
        return e.doc(FiW3Assets.LEASE, h);
    }

    @Test void anExemptLeaseNeedsItsLimitThenExpensesEachPaymentAndNeverCreatesAnAssetOrALiability() {
        FiW3Env e = FiW3AssetsTest.env(); e.on(FiW3Assets.CFG_LEASE);
        e.fiEnv.ledger.addAccount(new com.alphaxine.alphavyne.fi.internal.domain.NewAccount("540900", "Lease expense (exempt leases)", "OTHER_EXP", "G_SGA"), "1000", "t");
        e.rule("LEASE_EXEMPT_PAYMENT", "LEASE_EXEMPT_EXPENSE", "540900", null); e.rule("LEASE_EXEMPT_PAYMENT", "LEASE_SETTLEMENT", "160200", null);
        Doc l = lease(e, Map.of());
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.LEASE, l.number(), "commence", Map.of())).getMessage().contains("limit is not set"));
        e.p.config().values.put(FiW3Assets.CFG_LEASE_SHORT_MONTHS, 12L);
        Doc c = e.act(FiW3Assets.LEASE, l.number(), "commence", Map.of());
        assertEquals(6, ((java.util.List<?>) c.data().get("schedule")).size()); assertEquals(0L, Data.lng(c.data(), "liability"));
        assertEquals(0, FiW3AssetsTest.bal(e, "110600")); assertEquals(0, FiW3AssetsTest.bal(e, "210300"));
        e.act(FiW3Assets.LEASE, l.number(), "pay", m("payment", 1L, "postingDate", "2026-04-30"));
        assertEquals(10_000, FiW3AssetsTest.bal(e, "540900"));
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, l.number(), "remeasure", m("effectiveDate", "2026-06-01", "newPaymentAmount", 1L, "reason", "x")));
        Doc tooLong = lease(e, Map.of("termMonths", 18L));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, tooLong.number(), "commence", Map.of())).getMessage().contains("above the short-term limit"));
    }

    @Test void aLowValueExemptionNeedsTheAssetValueUnderTheLimitAndARecognisedLeaseStillNeedsItsRate() {
        FiW3Env e = FiW3AssetsTest.env(); e.on(FiW3Assets.CFG_LEASE);
        e.p.config().values.put(FiW3Assets.CFG_LEASE_LOW_VALUE, 50_000L);
        Doc a = lease(e, Map.of("exemption", "LOW_VALUE"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, a.number(), "commence", Map.of())).getMessage().contains("value of the underlying asset"));
        Doc b = lease(e, Map.of("exemption", "LOW_VALUE", "underlyingValue", 60_000L));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, b.number(), "commence", Map.of())).getMessage().contains("above the low-value limit"));
        Doc r = lease(e, Map.of("exemption", ""));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, r.number(), "commence", Map.of())).getMessage().contains("needs the discount rate"));
    }
}
