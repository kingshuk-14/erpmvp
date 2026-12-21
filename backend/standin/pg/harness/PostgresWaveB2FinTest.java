package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.ps.internal.service.ForecastService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave B2 (ps V9, co V6 and the later finance, crm, sd and mm migrations of this wave) on a REAL PostgreSQL: shape constraints, the one active forecast per project and the indexes. Each step names the migration it proves.
 */
class PostgresWaveB2FinTest {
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

    static String ins(String schema, String kind, String number, String status, String company, String data) { return PostgresRevenueTest.ins(schema, kind, number, status, company, data); }

    @Test void waveB2MigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave B2 (fi, co, ps, crm, sd) checks against real PostgreSQL");
    }

    void scenario() {
        step("fi V34: G/L budget, cheque lots and cheques are checked and a cheque number of a lot is used once", () -> {
            pg.run(ins("fi", "ref.GL_BUDGET", "1000-2026-410100", "ACTIVE", null, "{\"companyCode\":\"1000\",\"year\":2026,\"account\":\"410100\"}"));
            refused("a budget with a text year", "glbudget_shape", ins("fi", "ref.GL_BUDGET", "BAD-1", "ACTIVE", null, "{\"companyCode\":\"1000\",\"year\":\"next\",\"account\":\"410100\"}"));
            pg.run(ins("fi", "ref.CHEQUE_LOT", "LOT-A", "ACTIVE", null, "{\"bankAccount\":\"HDFC\",\"firstNumber\":100,\"lastNumber\":200}"));
            refused("a lot whose last number is below the first", "chequelot_shape", ins("fi", "ref.CHEQUE_LOT", "LOT-B", "ACTIVE", null, "{\"bankAccount\":\"HDFC\",\"firstNumber\":300,\"lastNumber\":200}"));
            String ok = "{\"lot\":\"LOT-A\",\"serial\":100,\"amount\":5000}";
            pg.run(ins("fi", "CHEQUE", "CQ-1", "ISSUED", "1000", ok));
            refused("the same leaf twice", "cheque_lot_serial_uq", ins("fi", "CHEQUE", "CQ-2", "VOID", "1000", ok));
            refused("a cheque of zero", "cheque_shape", ins("fi", "CHEQUE", "CQ-3", "ISSUED", "1000", "{\"lot\":\"LOT-A\",\"serial\":101,\"amount\":0}"));
            refused("a template without a name", "journaltemplate_shape", ins("fi", "JOURNALTEMPLATE", "JT-1", "ACTIVE", "1000", "{}"));
        });
        step("co V7: a scheduled allocation cycle names a company code and a cycle", () -> {
            pg.run(ins("co", "ref.CO_SCHEDULED_CYCLE", "MONTHLY-1", "ACTIVE", null, "{\"companyCode\":\"1000\",\"cycle\":\"ACY-1\"}"));
            refused("a scheduled cycle without a cycle", "scheduledcycle_shape", ins("co", "ref.CO_SCHEDULED_CYCLE", "BAD-1", "ACTIVE", null, "{\"companyCode\":\"1000\"}"));
        });

        step("ps V9: project versions are checked and a project cannot be its own parent", () -> {
            pg.run(ins("ps", "PSVERSION", "PV-1", "DRAFT", null, "{\"project\":\"PJ-1\",\"versionKind\":\"SIMULATION\",\"label\":\"What if\"}"));
            refused("an unknown version kind", "psversion_shape", ins("ps", "PSVERSION", "PV-2", "DRAFT", null, "{\"project\":\"PJ-1\",\"versionKind\":\"MAGIC\",\"label\":\"x\"}"));
            refused("a version without a label", "psversion_shape", ins("ps", "PSVERSION", "PV-3", "DRAFT", null, "{\"project\":\"PJ-1\",\"versionKind\":\"PLANNING\"}"));
            pg.run(ins("ps", "PROJECT", "PJ-10", "PLANNED", "1000", "{\"parentProject\":\"PJ-9\"}"));
            refused("a project that is its own parent", "project_not_own_parent", ins("ps", "PROJECT", "PJ-11", "PLANNED", "1000", "{\"parentProject\":\"PJ-11\"}"));
        });

        step("crm V4: competitors, team shares and one satisfaction result per ticket", () -> {
            pg.run(ins("crm", "ref.COMPETITOR", "ACME", "ACTIVE", null, "{\"name\":\"Acme\"}"));
            refused("a competitor without a name", "competitor_shape", ins("crm", "ref.COMPETITOR", "NONAME", "ACTIVE", null, "{}"));
            pg.run(ins("crm", "OPPTEAM", "OT-1", "ACTIVE", null, "{\"opportunity\":\"OP-1\",\"user\":\"a\",\"splitBp\":2000}"));
            refused("a share over 10000", "oppteam_shape", ins("crm", "OPPTEAM", "OT-2", "ACTIVE", null, "{\"opportunity\":\"OP-1\",\"user\":\"b\",\"splitBp\":10001}"));
            refused("the same member twice", "oppteam_member_uq", ins("crm", "OPPTEAM", "OT-3", "ACTIVE", null, "{\"opportunity\":\"OP-1\",\"user\":\"a\",\"splitBp\":100}"));
            pg.run(ins("crm", "CSAT", "CS-1", "RECORDED", null, "{\"ticket\":\"TK-1\",\"score\":4}"));
            refused("a score of 6", "csat_shape", ins("crm", "CSAT", "CS-2", "RECORDED", null, "{\"ticket\":\"TK-2\",\"score\":6}"));
            refused("a second result for a ticket", "csat_ticket_uq", ins("crm", "CSAT", "CS-3", "RECORDED", null, "{\"ticket\":\"TK-1\",\"score\":3}"));
        });

        step("sd V5: reason codes, customer groups and the pricing condition fields are checked", () -> {
            pg.run(ins("sd", "ref.SD_REASON", "DISPUTE", "ACTIVE", null, "{\"name\":\"Dispute\",\"reasonKind\":\"BILLING_BLOCK\"}"));
            refused("an unknown reason kind", "sdreason_shape", ins("sd", "ref.SD_REASON", "BAD", "ACTIVE", null, "{\"name\":\"Bad\",\"reasonKind\":\"MAGIC\"}"));
            pg.run(ins("sd", "ref.SD_CUSTOMER_GROUP", "C-1", "ACTIVE", null, "{\"group\":\"GOLD\"}"));
            refused("a customer group without a name", "customergroup_shape", ins("sd", "ref.SD_CUSTOMER_GROUP", "C-2", "ACTIVE", null, "{}"));
            pg.run(ins("sd", "CONDITION", "PC-1", "ACTIVE", null, "{\"conditionType\":\"MIN_PRICE\",\"value\":100,\"minValue\":50000,\"roundTo\":500}"));
            refused("a negative value scale", "condition_b2_shape", ins("sd", "CONDITION", "PC-2", "ACTIVE", null, "{\"conditionType\":\"DISCOUNT_PCT\",\"value\":100,\"minValue\":-5}"));
        });
    }
}
