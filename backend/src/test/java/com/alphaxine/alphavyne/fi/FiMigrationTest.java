package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.migration.FiCompanyImporter;
import com.alphaxine.alphavyne.fi.internal.migration.GlAccountImporter;
import com.alphaxine.alphavyne.fi.internal.migration.OpenItemImporter;
import com.alphaxine.alphavyne.fi.internal.migration.OpeningBalanceImporter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Finance importers end to end over the real services and in-memory stores: validation messages, balanced OPENING documents, open items, idempotency, rollback. */
class FiMigrationTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026);
    private final MigrationService svc;
    private final ImportRunner runner;
    private final Principal admin = TestEnv.principal("migrator", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback",
            "fi.company.import", "fi.account.import", "fi.opening_balance.import", "fi.open_item.import"), Map.of());

    FiMigrationTest() {
        var store = new InMemoryMigrationStore();
        svc = new MigrationService(store, List.of(new FiCompanyImporter(env.companies), new GlAccountImporter(env.ledger),
                new OpeningBalanceImporter(env.ledger, env.store, env.posting, env.org, env.masterData),
                new OpenItemImporter(env.ledger, env.store, env.posting, env.org, env.masterData)), env.audit, env.clock);
        runner = new ImportRunner(svc);
    }

    private BatchView stage(String importer, String csv) { return svc.stage(new StageRequest(importer, csv, "x.csv", null, null, null), admin).batch(); }

    private void clearingAccount() {
        BatchView b = stage("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n329900,Data migration clearing,OTHER_EQUITY,G_APIC,,1000\n");
        assertEquals(1, b.valid());
        assertEquals("COMMITTED", runner.commit(b.id(), "ALL", 0, admin).status());
    }

    private static final String TB = "companyCode,postingDate,account,debit,credit,memo\n"
            + "1000,2026-04-01,160200,5000.50,,Bank\n"
            + "1000,2026-04-01,329900,,5000.50,Clearing\n";

    @Test void glAccountImporterValidatesLikeTheScreen() {
        BatchView b = stage("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n"
                + "110150,Tooling,PPE,G_PPE,,1000\n"
                + "99,Bad,PPE,G_PPE,,\n"
                + "110100,Dup,PPE,G_PPE,,\n");
        assertEquals(1, b.valid());
        assertEquals(2, b.invalid());
        assertThrows(PlatformException.Conflict.class, () -> runner.commit(b.id(), "ALL", 0, admin));   // a batch with invalid rows is never committed
        BatchView fixed = stage("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n110150,Tooling,PPE,G_PPE,,1000\n");
        assertEquals("COMMITTED", runner.commit(fixed.id(), "ALL", 0, admin).status());
        assertTrue(env.store.accounts().stream().anyMatch(a -> a.code().equals("110150")));
    }

    @Test void openingBalanceMustBalanceAndRefusesControlAccounts() {
        clearingAccount();
        BatchView unbalanced = stage("OPENING_BALANCE", "companyCode,postingDate,account,debit,credit,memo\n1000,2026-04-01,160200,100.00,,a\n1000,2026-04-01,329900,,90.00,b\n");
        assertTrue(unbalanced.invalid() >= 1, "the ledger's own dry run reports the imbalance");
        BatchView recon = stage("OPENING_BALANCE", "companyCode,postingDate,account,debit,credit,memo\n1000,2026-04-01,150100,100.00,,a\n1000,2026-04-01,329900,,100.00,b\n");
        assertTrue(svc.rows(recon.id(), "INVALID", 10, admin).get(0).errors().get(0).contains("OPEN_ITEM"));
        assertThrows(PlatformException.Conflict.class, () -> runner.commit(unbalanced.id(), "ALL", 0, admin));
    }

    @Test void openingBalancePostsOneOpeningDocumentIsIdempotentAndRollsBackByReversal() {
        clearingAccount();
        BatchView b = stage("OPENING_BALANCE", TB);
        assertEquals(2, b.valid());
        BatchView done = runner.commit(b.id(), "ALL", 0, admin);
        assertEquals("COMMITTED", done.status());
        assertEquals(2, done.committed());
        var rows = svc.rows(b.id(), null, 10, admin);
        assertEquals(1, rows.stream().map(r -> r.ref()).distinct().count());   // one document
        assertTrue(env.store.entries("1000").stream().anyMatch(e -> e.number().startsWith("MG")), "MIGRATION entry type uses the MG prefix");
        // re-run of the same file: everything is a duplicate, nothing posts twice
        BatchView again = stage("OPENING_BALANCE", TB);
        assertEquals(2, again.duplicate());
        assertEquals(0, again.valid());
        long entriesBefore = env.store.entries("1000").size();
        BatchView rb = svc.rollback(b.id(), admin);
        assertEquals("ROLLED_BACK", rb.status());
        assertEquals(entriesBefore + 1, env.store.entries("1000").size());   // the reversal is one more document; the original stays
    }

    @Test void openItemsCreateSubledgerItemsAndResolveLegacyPartners() {
        clearingAccount();
        String partner = env.partner("CUSTOMER");
        BatchView b = stage("OPEN_ITEM", "companyCode,kind,partner,documentNo,postingDate,amount,reconAccount,offsetAccount,currency,memo\n"
                + "1000,AR," + partner + ",INV-1,2026-04-02,118000.00,150100,329900,,Opening\n"
                + "1000,AR," + partner + ",CN-1,2026-04-03,-1000.00,150100,329900,,Credit memo\n");
        assertEquals(2, b.valid(), svc.rows(b.id(), null, 10, admin).toString());
        assertEquals("COMMITTED", runner.commit(b.id(), "ALL", 0, admin).status());
        List<OpenItem> items = env.subStore.items("1000", "AR", partner, true);
        assertEquals(2, items.size());
        assertEquals(117000_00L, items.stream().mapToLong(OpenItem::amountLocal).sum());
        BatchView vendorOnCustomer = stage("OPEN_ITEM", "companyCode,kind,partner,documentNo,postingDate,amount,reconAccount,offsetAccount\n1000,AP," + partner + ",V-1,2026-04-02,10.00,220100,329900\n");
        assertEquals(1, vendorOnCustomer.invalid());
        assertEquals("ROLLED_BACK", svc.rollback(b.id(), admin).status());
    }

    @Test void implausibleDatesAndMalformedCurrenciesAreRejectedWithReasons() {
        clearingAccount();
        BatchView d = stage("OPENING_BALANCE", "companyCode,postingDate,account,debit,credit,memo\n1000,1900-01-01,160200,5.00,,a\n1000,1900-01-01,329900,,5.00,b\n");
        assertEquals(2, d.invalid());
        assertTrue(svc.rows(d.id(), "INVALID", 10, admin).get(0).errors().get(0).contains("plausible range"));
        String partner = env.partner("CUSTOMER");
        BatchView c = stage("OPEN_ITEM", "companyCode,kind,partner,documentNo,postingDate,amount,reconAccount,offsetAccount,currency\n1000,AR," + partner + ",I-1,2026-04-02,1.00,150100,329900,inr\n");
        assertEquals(1, c.invalid());
        assertTrue(svc.rows(c.id(), "INVALID", 10, admin).get(0).errors().stream().anyMatch(e -> e.contains("three capital letters")));
    }

    @Test void importersAreGatedByTheirOwnPermission() {
        Principal onlyGeneric = TestEnv.principal("g", Set.of("migration.import.read", "migration.import.stage"), Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> svc.stage(new StageRequest("OPENING_BALANCE", TB, "x.csv", null, null, null), onlyGeneric));
        assertFalse(svc.importers(onlyGeneric).stream().anyMatch(i -> i.allowed()));
    }

    @Test void companyImporterSwitchesFinanceOn() {
        env.org.companies.put("2000", "INR");
        BatchView b = stage("FI_COMPANY", "companyCode,groupCurrency,fyStartMonth,firstFiscalYear\n2000,INR,4,2026\n9999,INR,4,2026\n");
        assertEquals(1, b.valid());
        assertEquals(1, b.invalid());
        BatchView ok = stage("FI_COMPANY", "companyCode,groupCurrency,fyStartMonth,firstFiscalYear\n2000,INR,4,2026\n");
        runner.commit(ok.id(), "ALL", 0, admin);
        assertTrue(env.store.company("2000").isPresent());
    }
}
