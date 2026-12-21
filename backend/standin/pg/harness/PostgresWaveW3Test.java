package harness;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave W3 (sd V8, mm V7, src V7) on a REAL PostgreSQL: shape constraints, uniqueness and indexes. Each step names the migration it proves. */
class PostgresWaveW3Test {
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

    @Test void waveW3MigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave W3 (sd, mm, src) checks against real PostgreSQL");
    }

    static String withAmount(String sql, String schema, long amount) { return sql.replace("INSERT INTO " + schema + ".record (kind,", "INSERT INTO " + schema + ".record (amount, kind,").replace("VALUES ('", "VALUES (" + amount + ", '"); }

    void scenario() {
        step("sd V8: copy control, checking groups, packaging, packing, scheduling agreements, down payments", () -> {
            pg.run(ins("sd", "ref.COPY_CONTROL", "QUOTATION-ORDER", "ACTIVE", null, "{\"sourceKind\":\"QUOTATION\",\"targetKind\":\"ORDER\"}"));
            refused("a rule whose code is not SOURCE-TARGET", "copycontrol_shape", ins("sd", "ref.COPY_CONTROL", "WRONG", "ACTIVE", null, "{\"sourceKind\":\"QUOTATION\",\"targetKind\":\"ORDER\"}"));
            refused("an order copied into a scheduling agreement", "copycontrol_shape", ins("sd", "ref.COPY_CONTROL", "ORDER-SCHED_AGREEMENT", "ACTIVE", null, "{\"sourceKind\":\"ORDER\",\"targetKind\":\"SCHED_AGREEMENT\"}"));
            pg.run(ins("sd", "ref.CHECK_GROUP", "CG1", "ACTIVE", null, "{\"scope\":\"STOCK_SUPPLY\",\"leadDays\":2}"));
            refused("an unknown scope", "checkgroup_shape", ins("sd", "ref.CHECK_GROUP", "CG2", "ACTIVE", null, "{\"scope\":\"EVERYTHING\"}"));
            refused("a negative lead time", "checkgroup_shape", ins("sd", "ref.CHECK_GROUP", "CG3", "ACTIVE", null, "{\"scope\":\"STOCK\",\"leadDays\":-1}"));
            pg.run(ins("sd", "ref.PACKAGING_MATERIAL", "PL1", "ACTIVE", null, "{\"tareG\":2000,\"maxGrossG\":500000}"));
            refused("a fractional tare weight", "packaging_shape", ins("sd", "ref.PACKAGING_MATERIAL", "PL2", "ACTIVE", null, "{\"tareG\":2.5}"));
            pg.run(ins("sd", "PACKING", "PK-1", "OPEN", "1000", "{\"delivery\":\"DL-1\"}"));
            refused("packing without a delivery", "packing_shape", ins("sd", "PACKING", "PK-2", "OPEN", "1000", "{}"));
            pg.run(ins("sd", "SCHED_AGREEMENT", "SA-1", "DRAFT", "1000", "{\"customer\":\"BP-1\",\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"));
            refused("an agreement that ends before it starts", "schedagr_shape", ins("sd", "SCHED_AGREEMENT", "SA-2", "DRAFT", "1000", "{\"customer\":\"BP-1\",\"validFrom\":\"2026-12-31\",\"validTo\":\"2026-01-01\"}"));
            pg.run(withAmount(ins("sd", "DOWN_PAYMENT", "DPR-1", "DRAFT", "1000", "{\"order\":\"SO-1\"}"), "sd", 5000));
            refused("a down payment of zero", "downpayment_shape", ins("sd", "DOWN_PAYMENT", "DPR-2", "DRAFT", "1000", "{\"order\":\"SO-1\"}"));
            refused("a down payment without an order", "downpayment_shape", withAmount(ins("sd", "DOWN_PAYMENT", "DPR-3", "DRAFT", "1000", "{}"), "sd", 5000));
        });
        step("mm V7: outline agreements, movement types, catalogue movements, revaluation, receipt cost, open GR/IR load", () -> {
            pg.run(ins("mm", "OUTLINE_AGREEMENT", "OAG-1", "DRAFT", "1000", "{\"agreementKind\":\"VALUE\",\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"));
            refused("an agreement that ends before it starts", "outline_shape", ins("mm", "OUTLINE_AGREEMENT", "OAG-2", "DRAFT", "1000", "{\"agreementKind\":\"VALUE\",\"validFrom\":\"2026-12-31\",\"validTo\":\"2026-01-01\"}"));
            refused("an unknown agreement kind", "outline_shape", ins("mm", "OUTLINE_AGREEMENT", "OAG-3", "DRAFT", "1000", "{\"agreementKind\":\"WISH\",\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"));
            pg.run(ins("mm", "ref.MOVEMENT_TYPE", "RTV", "ACTIVE", null, "{\"direction\":\"ISSUE\",\"approvalAbove\":100000}"));
            refused("an unknown direction", "movementtype_shape", ins("mm", "ref.MOVEMENT_TYPE", "BAD", "ACTIVE", null, "{\"direction\":\"SIDEWAYS\"}"));
            pg.run(ins("mm", "CAT_MOVEMENT", "CMV-1", "DRAFT", "1000", "{\"movementType\":\"RTV\",\"plant\":\"1010\"}"));
            refused("a movement without a plant", "catmove_shape", ins("mm", "CAT_MOVEMENT", "CMV-2", "DRAFT", "1000", "{\"movementType\":\"RTV\"}"));
            pg.run(ins("mm", "REVALUATION", "RVL-1", "DRAFT", "1000", "{\"mode\":\"PRICE\"}"));
            refused("an unknown revaluation mode", "reval_shape", ins("mm", "REVALUATION", "RVL-2", "DRAFT", "1000", "{\"mode\":\"GUESS\"}"));
            pg.run(ins("mm", "RECEIPT_COST", "LCD-1", "DRAFT", "1000", "{\"allocation\":\"VALUE\",\"goodsReceipt\":\"GR-1\"}"));
            refused("an allocation by weight", "landed_shape", ins("mm", "RECEIPT_COST", "LCD-2", "DRAFT", "1000", "{\"allocation\":\"WEIGHT\",\"goodsReceipt\":\"GR-1\"}"));
            pg.run(ins("mm", "OPEN_GRIR_LOAD", "OGL-1", "DRAFT", "1000", "{}"));
            refused("an opening load with no company", "grirload_shape", ins("mm", "OPEN_GRIR_LOAD", "OGL-2", "DRAFT", null, "{}"));
            pg.run(ins("mm", "PO", "PO-OAG", "DRAFT", "1000", "{\"outlineAgreement\":\"OAG-1\"}"));
        });
        step("src V7: a bid is a revision or an alternative, never both; supplier change requests", () -> {
            pg.run(ins("src", "BID", "BD-W3A", "SUBMITTED", "1000", "{\"revisionOf\":\"BD-1\"}"));
            pg.run(ins("src", "BID", "BD-W3B", "SUBMITTED", "1000", "{\"alternativeOf\":\"BD-1\"}"));
            refused("a bid that is both", "bid_revision_shape", ins("src", "BID", "BD-W3C", "SUBMITTED", "1000", "{\"revisionOf\":\"BD-1\",\"alternativeOf\":\"BD-2\"}"));
            pg.run(ins("src", "SUPPLIER_CHANGE", "SCR-1", "DRAFT", null, "{\"vendor\":\"BP-1\",\"changeKind\":\"BANK\",\"proposedValue\":\"123\"}"));
            refused("an unknown kind of change", "supplierchange_shape", ins("src", "SUPPLIER_CHANGE", "SCR-2", "DRAFT", null, "{\"vendor\":\"BP-1\",\"changeKind\":\"MOOD\",\"proposedValue\":\"123\"}"));
            refused("a change without a proposed value", "supplierchange_shape", ins("src", "SUPPLIER_CHANGE", "SCR-3", "DRAFT", null, "{\"vendor\":\"BP-1\",\"changeKind\":\"BANK\"}"));
        });
    }
}
