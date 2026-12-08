package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.internal.migration.TdsCodeImporter;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The customer-signed seed (ops/seed/tds) loads through the TDSCODE importer UNSIGNED, and the engine refuses it until a person enters the chartered accountant's sign-off. Stand-in harness only. */
class TdsSeedImportTest {
    private final TdsReceivableTest.T t = new TdsReceivableTest.T();
    private final MigrationService svc = new MigrationService(new InMemoryMigrationStore(), List.of(new TdsCodeImporter(t.e.p.records(), t.e.p.audit(), t.e.p.clock())), t.e.p.audit(), t.e.p.clock());
    private final ImportRunner runner = new ImportRunner(svc);
    private final Principal admin = TestEnv.principal("migrator", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", FiTds.P_CODE_IMPORT), Map.of());

    private static String seed() throws Exception { return Files.readString(Path.of("../ops/seed/tds/TDSCODE_seed.csv")); }

    private BatchView load(String csv) { return runner.commit(svc.stage(new StageRequest("TDSCODE", csv, "seed.csv", "seed", null, null), admin).batch().id(), "ALL", 0, admin); }

    @Test
    void theSeedLoadsAsSixUnsignedRowsAndNeverChangesAnExistingCode() throws Exception {
        BatchView b = load(seed());
        assertEquals("COMMITTED", b.status());
        List<Doc> codes = t.e.refs.list("fi", FiTds.TDSCODE, t.e.user).stream().filter(d -> d.number().startsWith("TDS-")).toList();
        assertEquals(6, codes.size());
        for (Doc d : codes) {
            assertTrue(d.data().get("signOffName") == null || String.valueOf(d.data().get("signOffName")).isBlank(), d.number() + " is loaded UNSIGNED");
            assertTrue(d.data().get("signOffDate") == null || String.valueOf(d.data().get("signOffDate")).isBlank());
        }
        // loading the same file again adds nothing and changes nothing
        BatchView again = svc.stage(new StageRequest("TDSCODE", seed(), "seed.csv", "again", null, null), admin).batch();
        assertEquals(0, again.valid(), "every code already exists: nothing is valid to add");
    }

    @Test
    void anUnsignedSeedRowDeductsNothingUntilTheSignOffIsEntered() throws Exception {
        load(seed());
        String party = t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).get(0).number();
        t.e.refs.update("fi", FiTds.TDSPARTY, party, new ReferenceService.Change(party, true, ErpEnv.m("companyCode", "1000", "party", t.f.customer, "direction", FiTds.RECEIVABLE, "tdsCode", "TDS-J-PROF", "validFrom", "2026-04-01")), t.e.user);
        Doc inv = t.invoiceWithTax(10, 0L);
        long expected = t.net(inv) / 10;   // the seed rate is not asserted here: the first application only has to be refused
        t.apply(t.receipt(t.gross(inv) - expected), inv);
        assertEquals("PARTIALLY_PAID", t.status(inv));
        assertEquals(0L, t.tdsReceivableAccount());
        assertEquals("REFUSED", t.e.tdsReceivable.openExceptions("1000").get(0).data().get("reasonCode"));
    }

    @Test
    void halfASignOffIsRejectedAndTheTemplateCarriesNoStatutoryValue() {
        String head = "code,name,itAct2025Ref,legacySection1961,natureCode,formRef,rateBp,thresholdSingleMinor,thresholdAggregateMinor,thresholdBasis,baseRule,effectiveFrom,effectiveTo,companyCode,tdsPayableAccountKey,tdsReceivableAccountKey,signOffName,signOffDate\n";
        BatchView half = svc.stage(new StageRequest("TDSCODE", head + "X-1,n,REF,,,,100,0,0,ANY,GROSS,2026-04-01,,,,,Some CA,\n", "h.csv", "h", null, null), admin).batch();
        assertEquals(0, half.valid());
        String tpl = svc.template("TDSCODE", true, admin).csv();
        assertTrue(tpl.contains("EXAMPLE-CODE"));
    }
}
