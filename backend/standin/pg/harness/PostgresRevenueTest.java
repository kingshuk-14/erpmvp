package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave A2 revenue and billing (A-1301; fi V22, sd V2, ps V4-V6) on a REAL PostgreSQL: the seeded events, the shape constraints, the claim uniqueness that prevents double billing, one active time and material plan per
 * project and one posted results analysis run per company.
 */
class PostgresRevenueTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    void refused(String why, String contains, String sql) {
        try { pg.run(sql); } catch (RuntimeException e) {
            if (String.valueOf(e.getMessage()).contains(contains)) return;
            throw new AssertionError("Refused for the wrong reason (" + why + "): " + e.getMessage());
        }
        throw new AssertionError("PostgreSQL accepted: " + why);
    }

    static String ins(String schema, String kind, String number, String status, String company, String data) {
        return "INSERT INTO " + schema + ".record (kind, number, company_code, status, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', " + (company == null ? "NULL" : "'" + company + "'") + ", '" + status + "', '" + data + "'::jsonb, 't', now(), 't', now())";
    }

    @Test void revenueMigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " revenue and billing checks against real PostgreSQL");
    }

    void scenario() {
        step("fi V22 seeds five events with balanced D/C lines and maps no account", () -> {
            assertEquals("5", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('SALES_DEBIT_MEMO', 'RA_CONTRACT_ASSET', 'RA_CONTRACT_LIABILITY', 'RA_DEFERRED_REVENUE', 'RA_WIP')"));
            assertEquals("0", pg.one("SELECT count(*) FROM (SELECT event_code FROM fi.posting_event_line WHERE event_code LIKE 'RA\\_%' GROUP BY event_code HAVING count(*) FILTER (WHERE side = 'D') = 0 OR count(*) FILTER (WHERE side = 'C') = 0) x"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.determination_rule WHERE event_code LIKE 'RA\\_%' OR event_code = 'SALES_DEBIT_MEMO'"));
        });

        step("sd V2: a source claim exists once per key; status and shape are checked", () -> {
            pg.run(ins("sd", "BILLSRC", "TM:TS-E1-2026-11-03|PJ-1/1.1", "HELD", null, "{\"invoice\":\"SI-1\"}"));
            refused("the same source claimed twice", "duplicate key", ins("sd", "BILLSRC", "TM:TS-E1-2026-11-03|PJ-1/1.1", "HELD", null, "{}"));
            refused("an unknown claim status", "billsrc_shape", ins("sd", "BILLSRC", "TM:other", "DONE", null, "{}"));
            refused("a posted service invoice without its ledger number", "svcinv_shape", ins("sd", "SVCINV", "SI-9", "POSTED", "1000", "{}"));
            pg.run(ins("sd", "SVCINV", "SI-9", "POSTED", "1000", "{\"fiNumber\":\"JE-1\"}"));
            refused("a memo request with an unknown type", "billreq_shape", ins("sd", "BILLREQ", "BR-1", "DRAFT", "1000", "{\"requestType\":\"REFUND\"}"));
            refused("a released memo request without its ledger number", "billreq_shape", ins("sd", "BILLREQ", "BR-2", "RELEASED", "1000", "{\"requestType\":\"CREDIT\"}"));
            pg.run(ins("sd", "BILLREQ", "BR-3", "RELEASED", "1000", "{\"requestType\":\"CREDIT\",\"fiNumber\":\"JE-2\"}"));
        });

        step("ps V4: rate cards need a positive whole-number rate, a currency, a start and a role or a consultant", () -> {
            String ok = "{\"grade\":\"G3\",\"currency\":\"INR\",\"ratePerHour\":100000,\"validFrom\":\"2026-01-01\"}";
            pg.run(ins("ps", "ref.RATE_CARD", "G3", "ACTIVE", null, ok));
            refused("a zero rate", "ratecard_shape", ins("ps", "ref.RATE_CARD", "Z", "ACTIVE", null, ok.replace("100000", "0")));
            refused("a fractional rate", "ratecard_shape", ins("ps", "ref.RATE_CARD", "F", "ACTIVE", null, ok.replace("100000", "10.5")));
            refused("neither role nor consultant", "ratecard_shape", ins("ps", "ref.RATE_CARD", "N", "ACTIVE", null, "{\"currency\":\"INR\",\"ratePerHour\":5,\"validFrom\":\"2026-01-01\"}"));
            refused("no currency", "ratecard_shape", ins("ps", "ref.RATE_CARD", "C", "ACTIVE", null, "{\"grade\":\"G3\",\"ratePerHour\":5,\"validFrom\":\"2026-01-01\"}"));
        });

        step("ps V4: plan modes are checked and a project has one active time and material plan", () -> {
            refused("an unknown mode", "svcplan_shape", ins("ps", "SVCPLAN", "SP-0", "ACTIVE", "1000", "{\"mode\":\"FIXED\",\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "SVCPLAN", "SP-1", "ACTIVE", "1000", "{\"mode\":\"TM\",\"project\":\"PJ-1\"}"));
            refused("a second active TM plan on the project", "svcplan_one_tm_per_project", ins("ps", "SVCPLAN", "SP-2", "ACTIVE", "1000", "{\"mode\":\"TM\",\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "SVCPLAN", "SP-3", "DRAFT", "1000", "{\"mode\":\"TM\",\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "SVCPLAN", "SP-4", "ACTIVE", "1000", "{\"mode\":\"MILESTONE\",\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "SVCPLAN", "SP-5", "ACTIVE", "1000", "{\"mode\":\"TM\",\"project\":\"PJ-2\"}"));
            refused("an executed run without a result", "billrun_shape", ins("ps", "BILLRUN", "BR-1", "EXECUTED", "1000", "{}"));
            pg.run(ins("ps", "BILLRUN", "BR-2", "EXECUTED", "1000", "{\"result\":{\"drafts\":[]}}"));
        });

        step("ps V5: revenue contracts need a known method and a positive price; one posted run per company", () -> {
            String ok = "{\"method\":\"RATABLE\",\"transactionPrice\":100000}";
            pg.run(ins("ps", "REVCONTRACT", "RC-1", "ACTIVE", "1000", ok));
            refused("an unknown method", "revcontract_shape", ins("ps", "REVCONTRACT", "RC-2", "ACTIVE", "1000", ok.replace("RATABLE", "GUESS")));
            refused("a zero price", "revcontract_shape", ins("ps", "REVCONTRACT", "RC-3", "ACTIVE", "1000", ok.replace("100000", "0")));
            refused("a posted run without its postings", "rarun_shape", ins("ps", "RARUN", "RA-0", "POSTED", "1000", "{}"));
            pg.run(ins("ps", "RARUN", "RA-1", "POSTED", "1000", "{\"postings\":[]}"));
            refused("a second posted run in the company", "rarun_one_posted", ins("ps", "RARUN", "RA-2", "POSTED", "1000", "{\"postings\":[]}"));
            pg.run(ins("ps", "RARUN", "RA-3", "REVERSED", "1000", "{\"postings\":[]}"));
            pg.run(ins("ps", "RARUN", "RA-4", "POSTED", "2000", "{\"postings\":[]}"));
        });

        step("ps V6 and sd V2 indexes exist and are partial", () -> {
            assertEquals("6", pg.one("SELECT count(*) FROM pg_indexes WHERE indexname IN ('record_svcinv_order', 'record_billreq_ref', 'record_billsrc_invoice', 'record_svcplan_project', 'record_revcontract_project', 'record_pscost_project') AND indexdef LIKE '%WHERE%'"));
            assertTrue(pg.one("SELECT indexdef FROM pg_indexes WHERE indexname = 'record_pscost_project'").contains("PSCOST"));
        });
    }
}
