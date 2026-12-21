package harness;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave W2 (crm V6, sd V7, mm V5, src V5) on a REAL PostgreSQL: shape constraints, uniqueness and indexes. Each step names the migration it proves. */
class PostgresWaveW2Test {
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

    @Test void waveW2MigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave W2 (crm, sd, mm, src) checks against real PostgreSQL");
    }

    void scenario() {
        step("crm V6: consent values, ticket time, target groups, mailings, web forms and service rates", () -> {
            pg.run(ins("crm", "LEAD", "LD-W2", "NEW", null, "{\"consent\":\"OPT_IN\",\"email\":\"a@x.test\"}"));
            refused("an unknown consent value", "consent_shape", ins("crm", "LEAD", "LD-W3", "NEW", null, "{\"consent\":\"MAYBE\"}"));
            pg.run(ins("crm", "TICKET_TIME", "TT-1", "DRAFT", null, "{\"ticket\":\"TK-1\",\"minutes\":90}"));
            refused("zero minutes", "tickettime_shape", ins("crm", "TICKET_TIME", "TT-2", "DRAFT", null, "{\"ticket\":\"TK-1\",\"minutes\":0}"));
            refused("more than a day", "tickettime_shape", ins("crm", "TICKET_TIME", "TT-3", "DRAFT", null, "{\"ticket\":\"TK-1\",\"minutes\":1441}"));
            refused("billed without an invoice", "tickettime_shape", ins("crm", "TICKET_TIME", "TT-4", "BILLED", null, "{\"ticket\":\"TK-1\",\"minutes\":30}"));
            pg.run(ins("crm", "TARGET_GROUP", "TG-1", "DRAFT", null, "{\"audience\":\"LEADS\",\"channel\":\"EMAIL\"}"));
            refused("a group for an unknown channel", "targetgroup_shape", ins("crm", "TARGET_GROUP", "TG-2", "DRAFT", null, "{\"audience\":\"LEADS\",\"channel\":\"FAX\"}"));
            pg.run(ins("crm", "MAILING", "ML-1", "DRAFT", null, "{\"targetGroup\":\"TG-1\",\"subject\":\"Hello\"}"));
            refused("a mailing sent without a date", "mailing_shape", ins("crm", "MAILING", "ML-2", "SENT", null, "{\"targetGroup\":\"TG-1\",\"subject\":\"Hello\"}"));
            pg.run(ins("crm", "ref.WEB_FORM", "WF1", "ACTIVE", null, "{\"name\":\"Contact us\"}"));
            refused("a web form without a name", "webform_shape", ins("crm", "ref.WEB_FORM", "WF2", "ACTIVE", null, "{}"));
            pg.run(ins("crm", "ref.SERVICE_RATE", "SR1", "ACTIVE", null, "{\"name\":\"Senior\",\"ratePerHour\":250000,\"currency\":\"INR\"}"));
            refused("a service rate with a fractional rate", "servicerate_shape", ins("crm", "ref.SERVICE_RATE", "SR2", "ACTIVE", null, "{\"name\":\"x\",\"ratePerHour\":2.5,\"currency\":\"INR\"}"));
        });
        step("sd V7: credit cases, commission plans and statements, rebates, export realisation, delivery schedules", () -> {
            pg.run(ins("sd", "CREDIT_CASE", "CR-1", "SUBMITTED", "1000", "{\"customer\":\"BP-1\",\"requestedLimit\":500000}"));
            refused("an approved case without a decider", "creditcase_shape", ins("sd", "CREDIT_CASE", "CR-2", "APPROVED", "1000", "{\"customer\":\"BP-1\",\"requestedLimit\":500000}"));
            refused("a negative limit", "creditcase_shape", ins("sd", "CREDIT_CASE", "CR-3", "DRAFT", "1000", "{\"customer\":\"BP-1\",\"requestedLimit\":-1}"));
            pg.run(ins("sd", "ref.COMMISSION_PLAN", "CP1", "ACTIVE", null, "{\"salesperson\":\"anna\",\"rateBp\":250}"));
            refused("a commission rate above 100 percent", "commissionplan_shape", ins("sd", "ref.COMMISSION_PLAN", "CP2", "ACTIVE", null, "{\"salesperson\":\"anna\",\"rateBp\":10001}"));
            pg.run(ins("sd", "COMMISSION_STMT", "CS-1", "DRAFT", "1000", "{\"salesperson\":\"anna\",\"fromDate\":\"2026-10-01\",\"toDate\":\"2026-10-31\",\"commissionTotal\":1200}"));
            refused("a statement whose period ends before it starts", "commissionstmt_shape", ins("sd", "COMMISSION_STMT", "CS-2", "DRAFT", "1000", "{\"salesperson\":\"anna\",\"fromDate\":\"2026-11-01\",\"toDate\":\"2026-10-31\",\"commissionTotal\":1}"));
            refused("a paid statement without a payment reference", "commissionstmt_shape", ins("sd", "COMMISSION_STMT", "CS-3", "PAID", "1000", "{\"salesperson\":\"anna\",\"fromDate\":\"2026-10-01\",\"toDate\":\"2026-10-31\",\"commissionTotal\":1}"));
            pg.run(ins("sd", "REBATE_AGREEMENT", "RB-1", "DRAFT", "1000", "{\"customer\":\"BP-1\",\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"));
            refused("a rebate that ends before it starts", "rebate_shape", ins("sd", "REBATE_AGREEMENT", "RB-2", "DRAFT", "1000", "{\"customer\":\"BP-1\",\"validFrom\":\"2026-12-31\",\"validTo\":\"2026-01-01\"}"));
            pg.run(ins("sd", "EXPORT_REALISATION", "ER-1", "OPEN", "1000", "{\"amount\":1000,\"realised\":400}"));
            refused("more realised than invoiced", "realisation_shape", ins("sd", "EXPORT_REALISATION", "ER-2", "OPEN", "1000", "{\"amount\":1000,\"realised\":1001}"));
            refused("realised status with a part receipt", "realisation_shape", ins("sd", "EXPORT_REALISATION", "ER-3", "REALISED", "1000", "{\"amount\":1000,\"realised\":400}"));
            pg.run(ins("sd", "ORDER_SCHEDULE", "OS-1", "DRAFT", "1000", "{\"salesOrder\":\"SO-9\"}"));
            refused("a second live schedule for the order", "schedule_order_uq", ins("sd", "ORDER_SCHEDULE", "OS-2", "DRAFT", "1000", "{\"salesOrder\":\"SO-9\"}"));
            pg.run(ins("sd", "ORDER_SCHEDULE", "OS-3", "CANCELLED", "1000", "{\"salesOrder\":\"SO-9\"}"));
        });
        step("mm V5: physical inventory count", () -> {
            pg.run(ins("mm", "PHYSCOUNT", "PIC-1", "COUNTING", "1000", "{\"plant\":\"1010\",\"storageLocation\":\"0001\"}"));
            refused("a count without a storage location", "physcount_shape", ins("mm", "PHYSCOUNT", "PIC-2", "DRAFT", "1000", "{\"plant\":\"1010\"}"));
            refused("a counted document without the person who counted", "physcount_shape", ins("mm", "PHYSCOUNT", "PIC-3", "COUNTED", "1000", "{\"plant\":\"1010\",\"storageLocation\":\"0001\"}"));
            refused("an approved count without an approver", "physcount_shape", ins("mm", "PHYSCOUNT", "PIC-4", "APPROVED", "1000", "{\"plant\":\"1010\",\"storageLocation\":\"0001\",\"countedBy\":\"a\"}"));
            pg.run(ins("mm", "PHYSCOUNT", "PIC-5", "APPROVED", "1000", "{\"plant\":\"1010\",\"storageLocation\":\"0001\",\"countedBy\":\"a\",\"approvedBy\":\"b\"}"));
        });
        step("mm V6: plant data limits, batch master (unique per material, plant and batch), one live schedule per order", () -> {
            pg.run(ins("mm", "MATPLANT", "MV-W2A", "ACTIVE", "1000", "{\"material\":\"M-1\",\"plant\":\"1010\",\"mrpType\":\"MRP\",\"minStock\":1000,\"maxStock\":5000}"));
            refused("an unknown planning type", "matplant_w2_shape", ins("mm", "MATPLANT", "MV-W2B", "ACTIVE", "1000", "{\"material\":\"M-2\",\"plant\":\"1010\",\"mrpType\":\"MAGIC\"}"));
            refused("a minimum above the maximum", "matplant_w2_shape", ins("mm", "MATPLANT", "MV-W2C", "ACTIVE", "1000", "{\"material\":\"M-3\",\"plant\":\"1010\",\"minStock\":9000,\"maxStock\":5000}"));
            pg.run(ins("mm", "BATCH_MASTER", "BM-1", "UNRESTRICTED", null, "{\"material\":\"M-1\",\"plant\":\"1010\",\"batch\":\"B1\",\"expiryDate\":\"2027-01-01\"}"));
            refused("the same batch twice", "batchmaster_uq", ins("mm", "BATCH_MASTER", "BM-2", "UNRESTRICTED", null, "{\"material\":\"M-1\",\"plant\":\"1010\",\"batch\":\"B1\"}"));
            refused("a malformed expiry date", "batchmaster_shape", ins("mm", "BATCH_MASTER", "BM-3", "UNRESTRICTED", null, "{\"material\":\"M-1\",\"plant\":\"1010\",\"batch\":\"B9\",\"expiryDate\":\"1 Jan\"}"));
            pg.run(ins("mm", "PO_SCHEDULE", "PSL-1", "DRAFT", "1000", "{\"po\":\"PO-9\"}"));
            refused("a second live schedule for the order", "poschedule_po_uq", ins("mm", "PO_SCHEDULE", "PSL-2", "DRAFT", "1000", "{\"po\":\"PO-9\"}"));
            pg.run(ins("mm", "PO_SCHEDULE", "PSL-3", "CANCELLED", "1000", "{\"po\":\"PO-9\"}"));
        });
        step("src V6: portal invoice kind and credit memo reference, open events", () -> {
            pg.run(ins("src", "PORTALINV", "PI-W2A", "SUBMITTED", null, "{\"docKind\":\"CREDIT_MEMO\",\"creditFor\":\"SI-1\",\"vendor\":\"BP-1\",\"invoiceNumber\":\"CM-1\"}"));
            refused("a credit memo that names no invoice", "portalinv_w2_shape", ins("src", "PORTALINV", "PI-W2B", "SUBMITTED", null, "{\"docKind\":\"CREDIT_MEMO\",\"vendor\":\"BP-1\",\"invoiceNumber\":\"CM-2\"}"));
            refused("an unknown document kind", "portalinv_w2_shape", ins("src", "PORTALINV", "PI-W2C", "SUBMITTED", null, "{\"docKind\":\"DEBIT\",\"vendor\":\"BP-1\",\"invoiceNumber\":\"D-1\"}"));
            pg.run(ins("src", "RFQ", "RFQ-W2A", "DRAFT", "1000", "{\"publicEvent\":true}"));
            refused("a public flag that is not a boolean", "rfq_public_shape", ins("src", "RFQ", "RFQ-W2B", "DRAFT", "1000", "{\"publicEvent\":\"yes\"}"));
        });
        step("src V5: bid security", () -> {
            pg.run(ins("src", "BID_SECURITY", "BSC-1", "RECEIVED", null, "{\"securityKind\":\"EMD\",\"instrument\":\"BANK_GUARANTEE\",\"amount\":500000,\"reference\":\"BG-1\"}"));
            refused("an unknown kind", "bidsecurity_shape", ins("src", "BID_SECURITY", "BSC-2", "RECEIVED", null, "{\"securityKind\":\"GIFT\",\"instrument\":\"BANK_GUARANTEE\",\"amount\":1,\"reference\":\"x\"}"));
            refused("a zero amount", "bidsecurity_shape", ins("src", "BID_SECURITY", "BSC-3", "RECEIVED", null, "{\"securityKind\":\"EMD\",\"instrument\":\"TRANSFER\",\"amount\":0,\"reference\":\"x\"}"));
            refused("a released security without the person who released it", "bidsecurity_shape", ins("src", "BID_SECURITY", "BSC-4", "RELEASED", null, "{\"securityKind\":\"EMD\",\"instrument\":\"TRANSFER\",\"amount\":5,\"reference\":\"x\"}"));
        });
    }
}
