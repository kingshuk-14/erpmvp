package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.api.FiW3Group;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.FiConsolidationService;
import com.alphaxine.alphavyne.fi.internal.service.IntercompanyService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-141 rule-based eliminations: income against expense, investment against equity at the share held, with non-controlling interest and goodwill. */
class FiW3ConsolidationTest {
    final FiEnv env = new FiEnv().company("1000", "INR", "INR", 2026).company("2000", "INR", "INR", 2026);
    final InMemoryRecordStores stores = new InMemoryRecordStores();
    final IntercompanyService ic = new IntercompanyService(stores, env.subledger, env.store, env.fx);
    final com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig cfg = new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig();
    final boolean[] on = {false};
    final FiConsolidationService svc = new FiConsolidationService(stores, ic, env.store, cfg);

    void post(String company, DraftLine... l) { env.ledger.post(new Draft(company, LocalDate.parse("2026-11-10"), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(l), null), "t"); }
    static DraftLine dr(String a, long x) { return new DraftLine(a, x, 0L, null); }
    static DraftLine cr(String a, long x) { return new DraftLine(a, 0L, x, null); }

    void rule(String code, Map<String, Object> d) { stores.of("fi").insert(new Doc(0, "ref." + FiW3Group.ELIM_RULE, code, null, "ACTIVE", null, null, null, 0, d, "t", Instant.now(), "t", Instant.now(), 0)); }

    void run() {
        Doc d = new Doc(0, FiExt.ICELIM, "IE-1", null, "DRAFT", null, null, null, 0, Map.of("companyCodes", "1000,2000", "asOf", "2026-11-30", "groupCurrency", "INR"), "t", Instant.now(), "t", Instant.now(), 0);
        stores.of("fi").insert(ic.onTransition(ic.beforeSave(d), "calculate").withNumber("IE-1").withStatus("CALCULATED"));
    }

    @SuppressWarnings("unchecked")
    @Test void offRefusesThenIncomeAgainstExpenseEliminatesTheLowerAmountAndShowsTheDifference() {
        post("1000", dr("160200", 500), cr("410100", 500));
        post("2000", dr("550100", 450), cr("160200", 450));
        rule("R1", Map.of("kind", "PL_PAIR", "companyA", "1000", "accountA", "410100", "companyB", "2000", "accountB", "550100"));
        run();
        assertThrows(PlatformException.Conflict.class, () -> svc.extended("IE-1"));
        cfg.values.put(FiW3Group.CFG_ELIM, true);
        Map<String, Object> r = svc.extended("IE-1");
        assertEquals(true, r.get("balanced"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        Map<String, Object> income = rows.stream().filter(x -> "410100".equals(x.get("account"))).findFirst().orElseThrow();
        assertEquals(50L, Data.lng(income, "credit"), "500 income less the 450 eliminated");
        assertEquals(0L, Data.lng(rows.stream().filter(x -> "550100".equals(x.get("account"))).findFirst().orElseThrow(), "debit"));
        assertEquals(50L, Data.lng(((List<Map<String, Object>>) r.get("notes")).get(0), "difference"));
    }

    @SuppressWarnings("unchecked")
    @Test void investmentAgainstEquityAtEightyPercentGivesNonControllingInterestAndGoodwill() {
        post("1000", dr("110400", 100_000), cr("160200", 100_000));
        post("2000", dr("160200", 50_000), cr("310100", 50_000));
        rule("R2", Map.of("kind", "INVESTMENT_EQUITY", "companyA", "1000", "accountA", "110400", "companyB", "2000", "accountB", "310100", "ownershipBp", 8000L, "goodwillAccount", "110800", "nciAccount", "310900"));
        run(); cfg.values.put(FiW3Group.CFG_ELIM, true);
        Map<String, Object> r = svc.extended("IE-1");
        assertEquals(true, r.get("balanced"));
        Map<String, Object> n = ((List<Map<String, Object>>) r.get("notes")).get(0);
        assertEquals(40_000L, Data.lng(n, "shareOfEquity")); assertEquals(10_000L, Data.lng(n, "nonControllingInterest")); assertEquals(60_000L, Data.lng(n, "differenceToGoodwillOrReserve"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(0L, Data.lng(rows.stream().filter(x -> "110400".equals(x.get("account"))).findFirst().orElseThrow(), "debit"));
        assertEquals(60_000L, Data.lng(rows.stream().filter(x -> "110800".equals(x.get("account"))).findFirst().orElseThrow(), "debit"));
        assertEquals(10_000L, Data.lng(rows.stream().filter(x -> "310900".equals(x.get("account"))).findFirst().orElseThrow(), "credit"));
    }

    @Test void aRuleWithoutItsShareOrAccountsFailsClosed() {
        post("1000", dr("110400", 1000), cr("160200", 1000)); post("2000", dr("160200", 500), cr("310100", 500));
        rule("R3", Map.of("kind", "INVESTMENT_EQUITY", "companyA", "1000", "accountA", "110400", "companyB", "2000", "accountB", "310100"));
        run(); cfg.values.put(FiW3Group.CFG_ELIM, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> svc.extended("IE-1")).getMessage().contains("ownershipBp"));
    }
}
