package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.TaxLines;
import com.alphaxine.alphavyne.fi.internal.service.GstReportService;
import com.alphaxine.alphavyne.fi.internal.service.GstService;
import com.alphaxine.alphavyne.fi.internal.service.TaxService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A-1303 (fi V28, V29) on a REAL PostgreSQL through the real Jdbc record store: the reverse-charge posting template line, the shape checks of the GST reference kinds, the tax register
 * (written by the engine, voidable once, never changed or deleted), and the reports read back from it.
 */
class PostgresGstTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    void refusedBy(String why, String contains, String sql) {
        try { pg.run(sql); } catch (RuntimeException e) {
            if (String.valueOf(e.getMessage()).contains(contains)) return;
            throw new AssertionError("Refused for the wrong reason (" + why + "): " + e.getMessage());
        }
        throw new AssertionError("PostgreSQL accepted: " + why);
    }

    static final String INS = "INSERT INTO fi.record (kind, number, company_code, status, doc_date, amount, data, created_by, created_at, updated_by, updated_at) VALUES ";

    @Test void gstRegisterAndReferenceDataWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " GST checks against real PostgreSQL");
    }

    void scenario() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00Z"), ZoneOffset.UTC);
        JdbcRecordStores records = new JdbcRecordStores(new JdbcTemplate());
        var cfg = new com.alphaxine.alphavyne.fi.AssetEnv.FakeConfig();
        GstService gst = new GstService(records, cfg, new TaxService(records, cfg), clock);
        GstReportService reports = new GstReportService(records);

        step("V28 adds the optional reverse-charge template line to the vendor invoice event", () -> {
            assertEquals("C|RCM_LIABILITY|true", pg.one("SELECT side || '|' || account_key || '|' || optional FROM fi.posting_event_line WHERE event_code = 'INVOICE_RECEIPT' AND component = 'RCM_TAX'"));
            assertEquals("5|6", pg.one("SELECT count(*) FILTER (WHERE line_no <= 5) || '|' || count(*) FROM fi.posting_event_line WHERE event_code = 'INVOICE_RECEIPT'"), "the five existing lines are untouched, one line is added");
        });

        step("V28 shape checks refuse a registration with a short GSTIN, a place-of-supply rule with an unknown basis and a credit rule with an unknown status", () -> {
            refusedBy("14-character GSTIN", "gst_ref_shape", INS + "('ref.GST_REGISTRATION', 'R1', NULL, 'ACTIVE', NULL, 0, '{\"companyCode\":\"1000\",\"stateCode\":\"11\",\"gstin\":\"12345678901234\",\"validFrom\":\"2026-01-01\"}', 'u', now(), 'u', now())");
            refusedBy("unknown basis", "gst_ref_shape", INS + "('ref.GST_POS_RULE', 'P1', NULL, 'ACTIVE', NULL, 0, '{\"priority\":\"1\",\"direction\":\"OUTPUT\",\"placeBasis\":\"SIDEWAYS\",\"validFrom\":\"2026-01-01\"}', 'u', now(), 'u', now())");
            refusedBy("unknown credit status", "gst_ref_shape", INS + "('ref.GST_ITC_RULE', 'I1', NULL, 'ACTIVE', NULL, 0, '{\"priority\":\"1\",\"status\":\"MAYBE\",\"validFrom\":\"2026-01-01\"}', 'u', now(), 'u', now())");
            pg.run(INS + "('ref.GST_ITC_RULE', 'I1', NULL, 'ACTIVE', NULL, 0, '{\"priority\":\"1\",\"status\":\"ELIGIBLE\",\"reason\":\"t\",\"validFrom\":\"2026-01-01\"}', 'u', now(), 'u', now())");
        });

        step("the engine writes the tax register through the real store: one record per line and component, read back by source", () -> {
            Map<String, Object> g = Map.of("direction", "INPUT", "supplierGstin", "S", "recipientGstin", "R", "placeOfSupply", "11", "scope", "INTER", "reverseCharge", false);
            List<Object> comps = List.of(Map.of("component", "CompC", "rule", "RC", "rateBp", 500L, "taxMinor", 20_000L, "determinationKey", "K-C"));
            Map<String, Object> line = new java.util.LinkedHashMap<>(Map.of("netAmount", 400_000L, "hsn", "H1", "taxCode", "GSTX", "itcStatus", "ELIGIBLE", "itcReason", "t"));
            line.put(TaxLines.COMPONENTS, comps);
            gst.register("1000", "MM_IV", "INV-1", "FI-1", LocalDate.parse("2026-11-10"), 1, "V1", g, List.of(line));
            gst.register("1000", "MM_IV", "INV-1", "FI-1", LocalDate.parse("2026-11-10"), 1, "V1", g, List.of(line));   // idempotent
            List<Doc> l = records.of("fi").list(RecordStore.Query.of(FiGst.GSTREG).company("1000").data("sourceNumber", "INV-1").limit(10));
            assertEquals(1, l.size());
            assertEquals(20_000L, l.get(0).amount());
            assertEquals("2026-11", pg.one("SELECT data ->> 'period' FROM fi.record WHERE kind = 'GSTREG'"));
        });

        step("the register can be voided once and never changed or deleted", () -> {
            refusedBy("changing the tax", "may only be voided", "UPDATE fi.record SET data = jsonb_set(data, '{tax}', '1') WHERE kind = 'GSTREG'");
            refusedBy("changing the amount", "may only be voided", "UPDATE fi.record SET amount = 1 WHERE kind = 'GSTREG'");
            refusedBy("deleting", "cannot be deleted", "DELETE FROM fi.record WHERE kind = 'GSTREG'");
            refusedBy("a bad period", "gstreg_shape", INS + "('GSTREG', 'X:1:1:1', '1000', 'ACTIVE', '2026-11-10', 0, '{\"period\":\"2026\",\"direction\":\"INPUT\",\"sourceKind\":\"a\",\"sourceNumber\":\"b\",\"tax\":0,\"base\":0,\"itcStatus\":\"\"}', 'u', now(), 'u', now())");
            gst.voidRegister("1000", "MM_IV", "INV-1", LocalDate.parse("2026-11-12"), "test");
            assertEquals("VOIDED|2026-11-12", pg.one("SELECT status || '|' || (data ->> 'voidedOn') FROM fi.record WHERE kind = 'GSTREG'"));
            refusedBy("un-voiding", "may only be voided", "UPDATE fi.record SET status = 'ACTIVE' WHERE kind = 'GSTREG'");
        });

        step("the reports read the register from PostgreSQL: the claim and its reversal net to zero", () -> {
            var itc = reports.itc("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
            assertEquals(0L, itc.netEligible());
            assertEquals(20_000L, itc.rows().get(0).claimed());
            assertEquals(20_000L, itc.rows().get(0).reversed());
            var l = reports.liability("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
            assertEquals(0L, l.netPayable());
            assertTrue(reports.itcCsv(itc).contains("REVERSAL"));
        });
    }
}
