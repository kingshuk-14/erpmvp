package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.internal.migration.TdsCodeImporter;
import com.alphaxine.alphavyne.platform.common.records.Data;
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
    void theLoadedSeedMatchesTheSignedTableAndPurchaseOfGoodsIsDoNotUse() throws Exception {
        load(seed());
        // code -> rate bp, single threshold, aggregate threshold (minor units), basis: the signed table of 2026-12-08 (A-722)
        Map<String, Object[]> signed = Map.of(
                "TDS-C-IND", new Object[] {100L, 3_000_000L, 10_000_000L, "SINGLE_OR_AGGREGATE"}, "TDS-C-OTH", new Object[] {200L, 3_000_000L, 10_000_000L, "SINGLE_OR_AGGREGATE"},
                "TDS-J-PROF", new Object[] {1000L, 0L, 5_000_000L, "AGGREGATE"}, "TDS-J-TECH", new Object[] {200L, 0L, 5_000_000L, "AGGREGATE"},
                "TDS-J-DIR", new Object[] {1000L, 0L, 0L, "ANY"}, "TDS-Q-GOODS", new Object[] {10L, 0L, 50_000_000L, "AGGREGATE"});
        for (var en : signed.entrySet()) {
            Doc d = t.e.refs.list("fi", FiTds.TDSCODE, t.e.user).stream().filter(x -> x.number().equals(en.getKey())).findFirst().orElseThrow();
            assertEquals(en.getValue()[0], Data.lng(d.data(), "rateBp"), en.getKey() + " rate");
            assertEquals(en.getValue()[1], Data.lng(d.data(), "thresholdSingleMinor"), en.getKey() + " single threshold");
            assertEquals(en.getValue()[2], Data.lng(d.data(), "thresholdAggregateMinor"), en.getKey() + " aggregate threshold");
            assertEquals(en.getValue()[3], d.data().get("thresholdBasis"), en.getKey() + " basis");
            assertEquals("EX_GST", d.data().get("baseRule"));
            assertEquals("2026-04-01", d.data().get("effectiveFrom"));
            assertEquals(en.getKey().equals("TDS-Q-GOODS"), Boolean.TRUE.equals(d.data().get("doNotUse")), en.getKey() + " do-not-use flag");
            assertTrue(d.data().get("signOffName") == null && d.data().get("signOffDate") == null, "no signatory is written into the seed");
        }
        // even SIGNED, the do-not-use code is refused by the engine until the flag is cleared; the party importer and the check reject an assignment too
        Doc q = t.e.refs.list("fi", FiTds.TDSCODE, t.e.user).stream().filter(x -> x.number().equals("TDS-Q-GOODS")).findFirst().orElseThrow();
        Map<String, Object> signedData = new java.util.LinkedHashMap<>(q.data()); signedData.put("signOffName", "test-fixture"); signedData.put("signOffDate", "2026-12-08");
        t.e.refs.update("fi", FiTds.TDSCODE, "TDS-Q-GOODS", new ReferenceService.Change("TDS-Q-GOODS", true, signedData), t.e.user);
        var c = t.e.tdsService.compute(new com.alphaxine.alphavyne.fi.api.TdsApi.TdsRequest("1000", t.f.customer, FiTds.RECEIVABLE, "TDS-Q-GOODS", java.time.LocalDate.of(2026, 11, 25), List.of(new com.alphaxine.alphavyne.fi.api.TdsApi.Line("X", 100_000_000L, 0L))));
        assertTrue(c.refused() && c.reason().contains("do-not-use"), c.reason());
        signedData.put("doNotUse", false);
        t.e.refs.update("fi", FiTds.TDSCODE, "TDS-Q-GOODS", new ReferenceService.Change("TDS-Q-GOODS", true, signedData), t.e.user);
        var c2 = t.e.tdsService.compute(new com.alphaxine.alphavyne.fi.api.TdsApi.TdsRequest("1000", t.f.customer, FiTds.RECEIVABLE, "TDS-Q-GOODS", java.time.LocalDate.of(2026, 11, 25), List.of(new com.alphaxine.alphavyne.fi.api.TdsApi.Line("X", 100_000_000L, 0L))));
        assertTrue(c2.applicable(), "explicitly enabled by clearing the flag: the code works");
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
