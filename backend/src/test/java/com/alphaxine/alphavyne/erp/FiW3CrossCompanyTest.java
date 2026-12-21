package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Group;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-010 cross-company journals with automatic intercompany clearing lines. Accounts are the test's own mapping. */
class FiW3CrossCompanyTest {
    static FiW3Env env() {
        FiW3Env e = FiW3AssetsTest.env();
        e.fiEnv.company("2000", "INR", null, 2026);
        e.ref(FiW3Group.IC_CLEARING, "A-B", m("companyA", "1000", "companyB", "2000", "receivableAccount", "150300", "payableAccount", "230800"));
        e.ref(FiW3Group.IC_CLEARING, "B-A", m("companyA", "2000", "companyB", "1000", "receivableAccount", "150300", "payableAccount", "230800"));
        return e;
    }

    static Doc journal(FiW3Env e, long credit, long debit) {
        return e.engine.create("fi", FiW3Group.CC_JOURNAL, m("companyCode", "1000", "partnerCompany", "2000", "postingDate", "2026-11-19", "currency", "INR", "reason", "Company 1000 pays an invoice of company 2000"),
                List.of(m("company", "INITIATING", "account", "160200", "credit", credit), m("company", "OTHER", "account", "550100", "debit", debit)), e.user);
    }

    @Test void eachCompanyGetsItsOwnBalancedEntryWithAClearingLineAndTheLedgersStayChained() {
        FiW3Env e = env();
        Doc d = journal(e, 100_000, 100_000);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Group.CC_JOURNAL, d.number(), "post", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Group.CFG_CROSS);
        Doc p = e.act(FiW3Group.CC_JOURNAL, d.number(), "post", Map.of());
        assertEquals("POSTED", p.status());
        var a = e.fiEnv.store.entries("1000").get(0); var b = e.fiEnv.store.entries("2000").get(0);
        assertEquals(p.data().get("entryInitiating"), a.number()); assertEquals(p.data().get("entryOther"), b.number());
        assertEquals(0, a.lines().stream().mapToLong(l -> l.debit() - l.credit()).sum()); assertEquals(0, b.lines().stream().mapToLong(l -> l.debit() - l.credit()).sum());
        assertTrue(a.lines().stream().anyMatch(l -> l.account().equals("150300") && l.debit() == 100_000), "1000 now has a receivable from 2000");
        assertTrue(b.lines().stream().anyMatch(l -> l.account().equals("230800") && l.credit() == 100_000), "2000 now owes 1000");
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok() && e.fiEnv.ledger.verifyChain("2000").ok());
        assertThrows(RuntimeException.class, () -> e.act(FiW3Group.CC_JOURNAL, d.number(), "post", Map.of()));
    }

    @Test void anUnbalancedDocumentOrMissingClearingAccountsRefuseAndPostNothing() {
        FiW3Env e = env(); e.on(FiW3Group.CFG_CROSS);
        assertThrows(PlatformException.Invalid.class, () -> journal(e, 100_000, 90_000));
        FiW3Env f = FiW3AssetsTest.env(); f.fiEnv.company("2000", "INR", null, 2026); f.on(FiW3Group.CFG_CROSS);
        Doc d = journal(f, 5_000, 5_000);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.act(FiW3Group.CC_JOURNAL, d.number(), "post", Map.of())).getMessage().contains("No intercompany clearing accounts"));
        assertEquals(0, f.fiEnv.store.entries("1000").size() + f.fiEnv.store.entries("2000").size());
        assertThrows(PlatformException.class, () -> e.ref(FiW3Group.IC_CLEARING, "BAD", m("companyA", "1000", "companyB", "1000", "receivableAccount", "150300", "payableAccount", "230800")));
    }

    @Test void aCompanyWithAnotherLocalCurrencyIsRefused() {
        FiW3Env e = FiW3AssetsTest.env(); e.fiEnv.company("3000", "USD", null, 2026); e.on(FiW3Group.CFG_CROSS);
        e.ref(FiW3Group.IC_CLEARING, "A-C", m("companyA", "1000", "companyB", "3000", "receivableAccount", "150300", "payableAccount", "230800"));
        Doc d = e.engine.create("fi", FiW3Group.CC_JOURNAL, m("companyCode", "1000", "partnerCompany", "3000", "postingDate", "2026-11-19", "currency", "INR", "reason", "x"),
                List.of(m("company", "INITIATING", "account", "160200", "credit", 10L), m("company", "OTHER", "account", "550100", "debit", 10L)), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Group.CC_JOURNAL, d.number(), "post", Map.of())).getMessage().contains("local currency"));
    }
}
