package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.internal.migration.TdsCodeImporter;
import com.alphaxine.alphavyne.fi.internal.migration.TdsPartyImporter;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-15: identifier, date, currency and sign checks, and the TDS_PARTY importer (TDS code and TAN of vendors and customers). Stand-in harness only. */
class Wp15ImportersTest {
    // fictional, structurally valid identifiers (the GSTIN check character was computed, nobody is registered under these)
    static final String GSTIN = "27AAPFU0939F1ZV";

    @Test void gstinShapeAndCheckCharacter() {
        IdentifierChecks.configure(null);   // the local shape checks; the configured validator is covered in Wave9IdentifierUnifyTest
        assertNull(IdentifierChecks.gstinProblem(GSTIN));
        assertTrue(IdentifierChecks.gstinProblem("27AAPFU0939F1ZX").contains("check character"));
        assertTrue(IdentifierChecks.gstinProblem("27aapfu0939f1zv").contains("not a GSTIN"));
        assertTrue(IdentifierChecks.gstinProblem("27AAPFU0939F1Z").contains("not a GSTIN"));
        assertTrue(IdentifierChecks.gstinProblem(null).contains("not a GSTIN"));
        assertEquals("AAPFU0939F", IdentifierChecks.panOfGstin(GSTIN));
    }

    @Test void panAndTanShape() {
        IdentifierChecks.configure(null);
        assertNull(IdentifierChecks.panProblem("AAPFU0939F"));
        assertNull(IdentifierChecks.tanProblem("MUMA12345B"));
        assertNotNull(IdentifierChecks.panProblem("AAPF0939FU"));
        assertNotNull(IdentifierChecks.tanProblem("AAPFU0939F"));
    }

    @Test void dateCurrencyAndSignChecks() {
        assertEquals("INR", ImportParse.currency("INR"));
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> ImportParse.currency("inr")).getMessage().contains("currency code"));
        LocalDate lo = LocalDate.of(2000, 1, 1), hi = LocalDate.of(2100, 1, 1);
        assertEquals(LocalDate.of(2026, 4, 1), ImportParse.dateBetween("2026-04-01", lo, hi));
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> ImportParse.dateBetween("1900-01-01", lo, hi)).getMessage().contains("plausible"));
        assertEquals(1050L, ImportParse.nonNegativeMoney("10.50", 2));
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> ImportParse.nonNegativeMoney("-1.00", 2)).getMessage().contains("unsigned"));
    }

    private final TdsReceivableTest.T t = new TdsReceivableTest.T();
    private final MigrationService svc = new MigrationService(new InMemoryMigrationStore(),
            List.of(new TdsCodeImporter(t.e.p.records(), t.e.p.audit(), t.e.p.clock()), new TdsPartyImporter(t.e.p.records(), t.e.p.audit(), t.e.p.clock(), t.e.p.org(), t.e.p.md())), t.e.p.audit(), t.e.p.clock());
    private final ImportRunner runner = new ImportRunner(svc);
    private final Principal admin = TestEnv.principal("migrator", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", FiTds.P_CODE_IMPORT, FiTds.P_PARTY_IMPORT), Map.of());

    private static final String HEAD = "key,companyCode,party,direction,tdsCode,validFrom,validTo,tan,pan,panAvailable\n";

    private BatchView stage(String csv) { return svc.stage(new StageRequest("TDS_PARTY", csv, "p.csv", null, null, null), admin).batch(); }

    @Test void tdsPartyRejectsBadRowsWithReasonsAndLoadsGoodOnesIdempotently() {
        String codeHead = "code,name,itAct2025Ref,rateBp,thresholdSingleMinor,thresholdAggregateMinor,thresholdBasis,baseRule,effectiveFrom,signOffName,signOffDate\n";
        BatchView c = svc.stage(new StageRequest("TDSCODE", codeHead + "WP15-A,n,REF,100,0,0,ANY,GROSS,2026-04-01,CA,2026-03-31\n", "c.csv", null, null, null), admin).batch();
        assertEquals("COMMITTED", runner.commit(c.id(), "ALL", 0, admin).status());
        String p = t.f.customer;
        String csv = HEAD
                + "TP-1,1000," + p + ",RECEIVABLE,WP15-A,2026-04-01,,MUMA12345B,AAPFU0939F,\n"      // good
                + "TP-2,1000," + p + ",RECEIVABLE,WP15-A,2026-04-01,,BADTAN,AAPFU0939F,\n"          // bad TAN
                + "TP-3,1000," + p + ",RECEIVABLE,NOPE,2026-04-01,,,,\n"                              // unknown code
                + "TP-4,1000,NOBODY,PAYABLE,WP15-A,2026-04-01,,,,\n"                                   // unknown party
                + "TP-5,1000," + p + ",SIDEWAYS,WP15-A,2026-04-01,,,,\n"                              // bad direction
                + "TP-6,1000," + p + ",RECEIVABLE,WP15-A,2026-04-01,2026-03-01,,,\n"                  // validTo before validFrom
                + "TP-7,1000," + p + ",PAYABLE,WP15-A,1900-01-01,,,,\n";                              // implausible date
        BatchView b = stage(csv);
        assertEquals(1, b.valid(), svc.rows(b.id(), "INVALID", 20, admin).toString());
        assertEquals(6, b.invalid());
        String errors = svc.errorsCsv(b.id(), admin).csv();
        assertTrue(errors.contains("TAN: 'BADTAN' is not a TAN"), errors);
        assertTrue(errors.contains("does not exist: import the TDSCODE table first"), errors);
        assertTrue(errors.contains("is not a business partner"), errors);
        assertTrue(errors.contains("Direction must be"), errors);
        assertTrue(errors.contains("Valid to is before valid from"), errors);
        assertTrue(errors.contains("plausible range"), errors);
        // a dry run (stage) wrote nothing
        assertTrue(t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).stream().noneMatch(d -> d.number().equals("TP-1")));
        BatchView good = stage(HEAD + "TP-1,1000," + p + ",RECEIVABLE,WP15-A,2026-04-01,,MUMA12345B,AAPFU0939F,\n");
        assertEquals("COMMITTED", runner.commit(good.id(), "ALL", 0, admin).status());
        Doc d = t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).stream().filter(x -> x.number().equals("TP-1")).findFirst().orElseThrow();
        assertEquals("MUMA12345B", d.data().get("tan"));
        assertEquals(true, d.data().get("panAvailable"));
        BatchView again = stage(HEAD + "TP-1,1000," + p + ",RECEIVABLE,WP15-A,2026-04-01,,MUMA12345B,AAPFU0939F,\n");
        assertEquals(0, again.valid());   // the load key already exists: nothing is added twice
        assertEquals("ROLLED_BACK", svc.rollback(good.id(), admin).status());
        assertEquals("INACTIVE", t.e.refs.list("fi", FiTds.TDSPARTY, t.e.user).stream().filter(x -> x.number().equals("TP-1")).findFirst().orElseThrow().status());
    }
}
