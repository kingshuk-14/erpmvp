package harness;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave W1 (crm V5, sd V6+, mm V4+, src V4+) on a REAL PostgreSQL: shape constraints, uniqueness and indexes. Each step names the migration it proves. */
class PostgresWaveW1Test {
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

    @Test void waveW1MigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave W1 (crm, sd, mm, src) checks against real PostgreSQL");
    }

    void scenario() {
        step("crm V5: contact links (one per contact and account, one primary per account), assets, articles, territories, rules and the NPS answer", () -> {
            pg.run(ins("crm", "CONTACT_LINK", "CL-1", "ACTIVE", null, "{\"contact\":\"CT-1\",\"customer\":\"BP-1\",\"primary\":true}"));
            refused("the same link twice", "contactlink_uq", ins("crm", "CONTACT_LINK", "CL-2", "ACTIVE", null, "{\"contact\":\"CT-1\",\"customer\":\"BP-1\"}"));
            refused("a second primary at the account", "contactlink_primary_uq", ins("crm", "CONTACT_LINK", "CL-3", "ACTIVE", null, "{\"contact\":\"CT-2\",\"customer\":\"BP-1\",\"primary\":true}"));
            pg.run(ins("crm", "CONTACT_LINK", "CL-4", "ACTIVE", null, "{\"contact\":\"CT-2\",\"customer\":\"BP-1\",\"primary\":false}"));
            refused("a link without a customer", "contactlink_shape", ins("crm", "CONTACT_LINK", "CL-5", "ACTIVE", null, "{\"contact\":\"CT-3\"}"));
            pg.run(ins("crm", "INSTALLED_ASSET", "IA-1", "ACTIVE", null, "{\"customer\":\"BP-1\",\"product\":\"S/4\",\"serialNo\":\"PRD-1\"}"));
            refused("the same serial twice", "asset_serial_uq", ins("crm", "INSTALLED_ASSET", "IA-2", "ACTIVE", null, "{\"customer\":\"BP-1\",\"product\":\"S/4\",\"serialNo\":\"PRD-1\"}"));
            refused("an asset without a product", "asset_shape", ins("crm", "INSTALLED_ASSET", "IA-3", "ACTIVE", null, "{\"customer\":\"BP-1\"}"));
            pg.run(ins("crm", "KB_ARTICLE", "KB-1", "DRAFT", null, "{\"title\":\"Reset a user\",\"body\":\"SU01\"}"));
            refused("an article with the same title", "kb_title_uq", ins("crm", "KB_ARTICLE", "KB-2", "DRAFT", null, "{\"title\":\"reset a USER\",\"body\":\"x\"}"));
            refused("an article without text", "kb_shape", ins("crm", "KB_ARTICLE", "KB-3", "DRAFT", null, "{\"title\":\"No text\"}"));
            pg.run(ins("crm", "ref.TERRITORY", "EAST", "ACTIVE", null, "{\"name\":\"East\",\"sequence\":1}"));
            refused("a territory without a sequence", "territory_shape", ins("crm", "ref.TERRITORY", "BAD", "ACTIVE", null, "{\"name\":\"x\"}"));
            refused("a canned reply without text", "cannedreply_shape", ins("crm", "ref.CANNED_REPLY", "BAD", "ACTIVE", null, "{\"name\":\"x\"}"));
            pg.run(ins("crm", "ref.AUTOMATION_RULE", "R1", "ACTIVE", null, "{\"object\":\"TICKET\",\"event\":\"SAVE\",\"action\":\"BLOCK\",\"sequence\":1}"));
            refused("a rule with an unknown action", "automation_shape", ins("crm", "ref.AUTOMATION_RULE", "R2", "ACTIVE", null, "{\"object\":\"TICKET\",\"event\":\"SAVE\",\"action\":\"DELETE\",\"sequence\":1}"));
            pg.run(ins("crm", "CSAT", "CS-10", "RECORDED", null, "{\"ticket\":\"TK-10\",\"score\":4,\"npsScore\":10}"));
            refused("an NPS answer of 11", "csat_nps_shape", ins("crm", "CSAT", "CS-11", "RECORDED", null, "{\"ticket\":\"TK-11\",\"score\":4,\"npsScore\":11}"));
        });
        step("sd V6: sales areas (unique per org, channel, division, office), customer sales data, document types, incompletion rules, authorisations, customer-material, price unit and scale type, REJECTION reason, inquiry", () -> {
            pg.run(ins("sd", "ref.SD_REASON", "NOBUDGET", "ACTIVE", null, "{\"name\":\"No budget\",\"reasonKind\":\"REJECTION\"}"));
            refused("a reason of an unknown kind", "sdreason_shape", ins("sd", "ref.SD_REASON", "BAD", "ACTIVE", null, "{\"name\":\"x\",\"reasonKind\":\"OTHER\"}"));
            pg.run(ins("sd", "ref.SALES_AREA", "SA1", "ACTIVE", null, "{\"name\":\"A\",\"salesOrg\":\"SO1\",\"channel\":\"DIR\",\"division\":\"CONS\"}"));
            refused("the same area twice", "salesarea_uq", ins("sd", "ref.SALES_AREA", "SA2", "ACTIVE", null, "{\"name\":\"B\",\"salesOrg\":\"SO1\",\"channel\":\"DIR\",\"division\":\"CONS\"}"));
            refused("an area without a division", "salesarea_shape", ins("sd", "ref.SALES_AREA", "SA3", "ACTIVE", null, "{\"name\":\"C\",\"salesOrg\":\"SO1\",\"channel\":\"DIR\"}"));
            pg.run(ins("sd", "ref.CUSTOMER_SALES", "BP-10", "ACTIVE", null, "{\"parentCustomer\":\"BP-1\"}"));
            refused("a customer that is its own parent", "customersales_shape", ins("sd", "ref.CUSTOMER_SALES", "BP-11", "ACTIVE", null, "{\"parentCustomer\":\"BP-11\"}"));
            pg.run(ins("sd", "ref.SALES_DOC_TYPE", "SVC", "ACTIVE", null, "{\"name\":\"Service\",\"docKind\":\"ORDER\",\"validDays\":30}"));
            refused("a document type for neither kind", "salesdoctype_shape", ins("sd", "ref.SALES_DOC_TYPE", "BAD", "ACTIVE", null, "{\"name\":\"x\",\"docKind\":\"DELIVERY\"}"));
            pg.run(ins("sd", "ref.SD_INCOMPLETION", "R1", "ACTIVE", null, "{\"docKind\":\"ORDER\",\"field\":\"customerPO\",\"stage\":\"SAVE\"}"));
            refused("an incompletion rule with an unknown stage", "sdincompletion_shape", ins("sd", "ref.SD_INCOMPLETION", "R2", "ACTIVE", null, "{\"docKind\":\"ORDER\",\"field\":\"x\",\"stage\":\"LATER\"}"));
            pg.run(ins("sd", "ref.SD_AUTH", "U1", "ACTIVE", null, "{\"user\":\"clerk\",\"salesAreas\":\"*\",\"docTypes\":\"*\",\"activities\":\"ANY\"}"));
            refused("an authorisation without activities", "sdauth_shape", ins("sd", "ref.SD_AUTH", "U2", "ACTIVE", null, "{\"user\":\"clerk\",\"salesAreas\":\"*\",\"docTypes\":\"*\"}"));
            pg.run(ins("sd", "ref.CUSTMAT", "CM1", "ACTIVE", null, "{\"customer\":\"BP-1\",\"material\":\"M-1\",\"customerMaterial\":\"X-1\"}"));
            refused("the same customer and material twice", "custmat_uq", ins("sd", "ref.CUSTMAT", "CM2", "ACTIVE", null, "{\"customer\":\"BP-1\",\"material\":\"M-1\",\"customerMaterial\":\"X-2\"}"));
            pg.run(ins("sd", "CONDITION", "PC-W1", "ACTIVE", null, "{\"conditionType\":\"PRICE\",\"validFrom\":\"2026-01-01\",\"value\":1000,\"priceUnit\":100,\"scaleType\":\"GRADUATED\"}"));
            refused("a price unit of zero", "condition_w1_shape", ins("sd", "CONDITION", "PC-W2", "ACTIVE", null, "{\"conditionType\":\"PRICE\",\"validFrom\":\"2026-01-01\",\"value\":1000,\"priceUnit\":0}"));
            refused("an unknown scale type", "condition_w1_shape", ins("sd", "CONDITION", "PC-W3", "ACTIVE", null, "{\"conditionType\":\"PRICE\",\"validFrom\":\"2026-01-01\",\"value\":1000,\"scaleType\":\"STEP\"}"));
            pg.run(ins("sd", "INQUIRY", "IQ-1", "OPEN", null, "{\"customer\":\"BP-1\",\"subject\":\"Renewal\"}"));
            refused("an inquiry without a subject", "inquiry_shape", ins("sd", "INQUIRY", "IQ-2", "OPEN", null, "{\"customer\":\"BP-1\"}"));
        });
        step("mm V4: order types, vendor tax data, material types, alternative units (unique per material and unit), validity and value limit of an order", () -> {
            pg.run(ins("mm", "ref.PO_TYPE", "LIM", "ACTIVE", null, "{\"name\":\"Limit\",\"orderKind\":\"LIMIT\",\"maxValidityDays\":365}"));
            refused("an order type of an unknown kind", "potype_shape", ins("mm", "ref.PO_TYPE", "BAD", "ACTIVE", null, "{\"name\":\"x\",\"orderKind\":\"OTHER\"}"));
            pg.run(ins("mm", "ref.VENDOR_TAX", "V-1", "ACTIVE", null, "{\"panText\":\"as entered\",\"msmeRegistered\":true}"));
            pg.run(ins("mm", "ref.MATERIAL_TYPE", "SVC", "ACTIVE", null, "{\"name\":\"Service\"}"));
            refused("a material type without a name", "materialtype_shape", ins("mm", "ref.MATERIAL_TYPE", "BAD", "ACTIVE", null, "{}"));
            pg.run(ins("mm", "ref.UOM_ALT", "U1", "ACTIVE", null, "{\"material\":\"M-1\",\"altUom\":\"BOX\",\"numerator\":12,\"denominator\":1}"));
            refused("the same alternative unit twice", "uomalt_uq", ins("mm", "ref.UOM_ALT", "U2", "ACTIVE", null, "{\"material\":\"M-1\",\"altUom\":\"BOX\",\"numerator\":6,\"denominator\":1}"));
            refused("a conversion with a zero denominator", "uomalt_shape", ins("mm", "ref.UOM_ALT", "U3", "ACTIVE", null, "{\"material\":\"M-2\",\"altUom\":\"BOX\",\"numerator\":6,\"denominator\":0}"));
            pg.run(ins("mm", "PO", "PO-W1", "DRAFT", "1000", "{\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\",\"valueLimit\":50000}"));
            refused("a validity that ends before it starts", "po_w1_shape", ins("mm", "PO", "PO-W2", "DRAFT", "1000", "{\"validFrom\":\"2026-12-31\",\"validTo\":\"2026-01-01\"}"));
            refused("a negative value limit", "po_w1_shape", ins("mm", "PO", "PO-W3", "DRAFT", "1000", "{\"valueLimit\":-5}"));
        });
        step("src V4: sourcing tasks and supplier surveys", () -> {
            pg.run(ins("src", "SRC_TASK", "ST-1", "OPEN", null, "{\"rfq\":\"RFQ-1\",\"title\":\"Collect NDAs\",\"dueDate\":\"2026-12-01\"}"));
            refused("a task without a title", "srctask_shape", ins("src", "SRC_TASK", "ST-2", "OPEN", null, "{\"rfq\":\"RFQ-1\"}"));
            refused("a task with a malformed due date", "srctask_shape", ins("src", "SRC_TASK", "ST-3", "OPEN", null, "{\"rfq\":\"RFQ-1\",\"title\":\"x\",\"dueDate\":\"1 Dec\"}"));
            pg.run(ins("src", "SUPSURVEY", "SS-1", "DRAFT", null, "{\"vendor\":\"BP-1\",\"period\":\"2026-H2\"}"));
            refused("a survey without a period", "supsurvey_shape", ins("src", "SUPSURVEY", "SS-2", "DRAFT", null, "{\"vendor\":\"BP-1\"}"));
        });
        // W1-STEPS-NEXT
    }
}
