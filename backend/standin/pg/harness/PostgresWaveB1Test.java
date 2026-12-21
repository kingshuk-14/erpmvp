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
 * Wave B1 (ps V8, co V6 and the later finance, crm, sd and mm migrations of this wave) on a REAL PostgreSQL: shape constraints, the one active forecast per project and the indexes. Each step names the migration it proves.
 */
class PostgresWaveB1Test {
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

    @Test void waveB1MigrationsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave B1 checks against real PostgreSQL");
    }

    void scenario() {
        step("ps V8: one ACTIVE forecast per project, status checked", () -> {
            pg.run(ins("ps", "PSFORECAST", "FC-1", "ACTIVE", null, "{\"project\":\"PJ-1\"}"));
            refused("a second active forecast of the project", "psforecast_one_active", ins("ps", "PSFORECAST", "FC-2", "ACTIVE", null, "{\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "PSFORECAST", "FC-3", "SUPERSEDED", null, "{\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "PSFORECAST", "FC-4", "ACTIVE", null, "{\"project\":\"PJ-2\"}"));
            refused("an unknown forecast status", "psforecast_shape", ins("ps", "PSFORECAST", "FC-5", "DONE", null, "{\"project\":\"PJ-3\"}"));
        });

        step("ps V8: an allocation has a kind and a period, and an executed one carries its lines", () -> {
            String ok = "{\"allocKind\":\"ACTIVITY\",\"period\":\"2026-11\"}";
            pg.run(ins("ps", "PSACTALLOC", "AA-1", "DRAFT", "1000", ok));
            refused("an unknown kind", "psactalloc_shape", ins("ps", "PSACTALLOC", "AA-2", "DRAFT", "1000", "{\"allocKind\":\"MAGIC\",\"period\":\"2026-11\"}"));
            refused("a bad period", "psactalloc_shape", ins("ps", "PSACTALLOC", "AA-3", "DRAFT", "1000", "{\"allocKind\":\"ACTIVITY\",\"period\":\"2026-13\"}"));
            refused("executed without lines", "psactalloc_shape", ins("ps", "PSACTALLOC", "AA-4", "EXECUTED", "1000", ok));
            pg.run(ins("ps", "PSACTALLOC", "AA-5", "EXECUTED", "1000", "{\"allocKind\":\"OVERHEAD\",\"period\":\"2026-11\",\"lines\":[]}"));
        });

        step("ps V8: an overhead rate is a positive whole number of basis points with a cost element; a partner has a name", () -> {
            String ok = "{\"rateBp\":1250,\"costElement\":\"OVERHEAD\",\"name\":\"x\"}";
            pg.run(ins("ps", "ref.PS_OVERHEAD_RATE", "OH-1", "ACTIVE", null, ok));
            refused("a zero rate", "overheadrate_shape", ins("ps", "ref.PS_OVERHEAD_RATE", "OH-2", "ACTIVE", null, ok.replace("1250", "0")));
            refused("a fractional rate", "overheadrate_shape", ins("ps", "ref.PS_OVERHEAD_RATE", "OH-3", "ACTIVE", null, ok.replace("1250", "12.5")));
            refused("no cost element", "overheadrate_shape", ins("ps", "ref.PS_OVERHEAD_RATE", "OH-4", "ACTIVE", null, "{\"rateBp\":1250}"));
            refused("a partner without a name", "pspartner_shape", ins("ps", "PSPARTNER", "PP-1", "ACTIVE", null, "{\"project\":\"PJ-1\"}"));
            pg.run(ins("ps", "PSPARTNER", "PP-2", "ACTIVE", null, "{\"project\":\"PJ-1\",\"name\":\"A. Rao\"}"));
        });

        step("co V6: activity price rows need a method and its fields", () -> {
            String man = "{\"method\":\"MANUAL\",\"activityType\":\"IT\",\"costCentre\":\"CC-IT\",\"pricePerHour\":1500}";
            pg.run(ins("co", "ref.ACTIVITY_TYPE", "IT-1", "ACTIVE", null, man));
            refused("a manual row without a price", "activitytype_shape", ins("co", "ref.ACTIVITY_TYPE", "IT-2", "ACTIVE", null, man.replace(",\"pricePerHour\":1500", "")));
            refused("a zero price", "activitytype_shape", ins("co", "ref.ACTIVITY_TYPE", "IT-3", "ACTIVE", null, man.replace("1500", "0")));
            refused("an unknown method", "activitytype_shape", ins("co", "ref.ACTIVITY_TYPE", "IT-4", "ACTIVE", null, man.replace("MANUAL", "MAGIC")));
            String plan = "{\"method\":\"PLAN\",\"activityType\":\"IT\",\"costCentre\":\"CC-IT\",\"planYear\":2026,\"planHours\":1000}";
            pg.run(ins("co", "ref.ACTIVITY_TYPE", "IT-5", "ACTIVE", null, plan));
            refused("a plan row without hours", "activitytype_shape", ins("co", "ref.ACTIVITY_TYPE", "IT-6", "ACTIVE", null, plan.replace("\"planHours\":1000", "\"planHours\":0")));
            refused("a plan row with a two digit year", "activitytype_shape", ins("co", "ref.ACTIVITY_TYPE", "IT-7", "ACTIVE", null, plan.replace("2026", "26")));
        });

        step("co V6: consumption records, element groups and report definitions are checked", () -> {
            pg.run(ins("co", "ACTUSAGE", "AU-1", "POSTED", "1000", "{\"qtyMilli\":1000,\"source\":\"AA-1\"}"));
            refused("a consumption without its source", "actusage_shape", ins("co", "ACTUSAGE", "AU-2", "POSTED", "1000", "{\"qtyMilli\":1000}"));
            refused("a fractional quantity", "actusage_shape", ins("co", "ACTUSAGE", "AU-3", "POSTED", "1000", "{\"qtyMilli\":1.5,\"source\":\"x\"}"));
            pg.run(ins("co", "ref.CE_GROUP", "STAFF", "ACTIVE", null, "{\"members\":\"510000-519999\"}"));
            refused("an empty group", "cegroup_shape", ins("co", "ref.CE_GROUP", "EMPTY", "ACTIVE", null, "{\"members\":\" \"}"));
            pg.run(ins("co", "ref.CO_REPORT_DEF", "R1", "ACTIVE", null, "{\"groups\":\"STAFF\"}"));
            refused("a report without groups", "reportdef_shape", ins("co", "ref.CO_REPORT_DEF", "R2", "ACTIVE", null, "{}"));
        });

        step("fi V30: posting controls are checked (window per type, reconciliation account, limit, field status)", () -> {
            pg.run(ins("fi", "ref.POSTING_PERIOD_RULE", "ASSET", "ACTIVE", null, "{\"openFrom\":\"2026-11-01\",\"openTo\":\"2026-11-30\"}"));
            refused("a window of an unknown type", "postingperiodrule_shape", ins("fi", "ref.POSTING_PERIOD_RULE", "WIDGET", "ACTIVE", null, "{}"));
            refused("a window date that is not a date", "postingperiodrule_shape", ins("fi", "ref.POSTING_PERIOD_RULE", "AR", "ACTIVE", null, "{\"openFrom\":\"tomorrow\"}"));
            pg.run(ins("fi", "ref.RECON_ACCOUNT", "110400", "ACTIVE", null, "{\"reconType\":\"ASSET\"}"));
            refused("a reconciliation account with an unknown sub-ledger", "reconaccount_shape", ins("fi", "ref.RECON_ACCOUNT", "110300", "ACTIVE", null, "{\"reconType\":\"MAGIC\"}"));
            refused("a reconciliation account that is not an account number", "reconaccount_shape", ins("fi", "ref.RECON_ACCOUNT", "ABC", "ACTIVE", null, "{\"reconType\":\"ASSET\"}"));
            pg.run(ins("fi", "ref.POSTING_LIMIT", "LIM-1", "ACTIVE", null, "{\"maxAmount\":1000000,\"accountFrom\":\"550000\",\"accountTo\":\"559999\"}"));
            refused("a zero limit", "postinglimit_shape", ins("fi", "ref.POSTING_LIMIT", "LIM-2", "ACTIVE", null, "{\"maxAmount\":0}"));
            refused("a limit without an amount", "postinglimit_shape", ins("fi", "ref.POSTING_LIMIT", "LIM-3", "ACTIVE", null, "{}"));
            pg.run(ins("fi", "ref.FIELD_STATUS", "550100", "ACTIVE", null, "{\"memo\":\"REQUIRED\"}"));
            refused("an unknown field status", "fieldstatus_shape", ins("fi", "ref.FIELD_STATUS", "550200", "ACTIVE", null, "{\"memo\":\"MAYBE\"}"));
        });

        step("fi V31: a reversal reason has a name and a date rule", () -> {
            pg.run(ins("fi", "ref.REVERSAL_REASON", "ERR", "ACTIVE", null, "{\"name\":\"Posted in error\",\"dateRule\":\"ORIGINAL\"}"));
            refused("a reason without a name", "reversalreason_shape", ins("fi", "ref.REVERSAL_REASON", "NONAME", "ACTIVE", null, "{}"));
            refused("an unknown date rule", "reversalreason_shape", ins("fi", "ref.REVERSAL_REASON", "BADRULE", "ACTIVE", null, "{\"name\":\"x\",\"dateRule\":\"SOMETIME\"}"));
        });

        step("fi V32: a change of a posted entry names the entry, one of two fields and a short new value", () -> {
            pg.run(ins("fi", "ENTRYCHANGE", "EC-1", "DRAFT", "1000", "{\"entryNumber\":\"JV/26-27/000001\",\"field\":\"REFERENCE\",\"newValue\":\"INV-2\"}"));
            refused("an unknown field", "entrychange_shape", ins("fi", "ENTRYCHANGE", "EC-2", "DRAFT", "1000", "{\"entryNumber\":\"JV/1\",\"field\":\"AMOUNT\",\"newValue\":\"1\"}"));
            refused("no entry", "entrychange_shape", ins("fi", "ENTRYCHANGE", "EC-3", "DRAFT", "1000", "{\"field\":\"NARRATION\",\"newValue\":\"x\"}"));
        });

        step("fi V33: disputes, promises to pay and collection activities are checked", () -> {
            pg.run(ins("fi", "DISPUTE", "DSP-1", "OPEN", "1000", "{\"amount\":3000,\"customer\":\"C1\",\"reason\":\"PRICE\"}"));
            refused("a dispute without an amount", "dispute_shape", ins("fi", "DISPUTE", "DSP-2", "OPEN", "1000", "{\"customer\":\"C1\",\"reason\":\"PRICE\"}"));
            refused("a dispute with an unknown reason", "dispute_shape", ins("fi", "DISPUTE", "DSP-3", "OPEN", "1000", "{\"amount\":5,\"customer\":\"C1\",\"reason\":\"MOOD\"}"));
            refused("a resolved dispute without an outcome", "dispute_shape", ins("fi", "DISPUTE", "DSP-4", "RESOLVED", "1000", "{\"amount\":5,\"customer\":\"C1\",\"reason\":\"PRICE\"}"));
            pg.run(ins("fi", "PROMISE", "PTP-1", "OPEN", "1000", "{\"amount\":100,\"customer\":\"C1\",\"promisedOn\":\"2026-12-01\"}"));
            refused("a promise without a date", "promise_shape", ins("fi", "PROMISE", "PTP-2", "OPEN", "1000", "{\"amount\":100,\"customer\":\"C1\"}"));
            pg.run(ins("fi", "COLLACT", "COL-1", "DONE", "1000", "{\"customer\":\"C1\",\"channel\":\"CALL\",\"note\":\"called\"}"));
            refused("an activity without a note", "collact_shape", ins("fi", "COLLACT", "COL-2", "DONE", "1000", "{\"customer\":\"C1\",\"channel\":\"CALL\"}"));
        });

        step("crm V3: sales processes and lead assignment rules are checked", () -> {
            pg.run(ins("crm", "ref.SALES_PROCESS", "SERVICES", "ACTIVE", null, "{\"name\":\"Services\",\"oppType\":\"NEW_BUSINESS\"}"));
            refused("a process without a name", "salesprocess_shape", ins("crm", "ref.SALES_PROCESS", "NONAME", "ACTIVE", null, "{}"));
            refused("a process with an unknown type", "salesprocess_shape", ins("crm", "ref.SALES_PROCESS", "BADTYPE", "ACTIVE", null, "{\"name\":\"x\",\"oppType\":\"MAGIC\"}"));
            pg.run(ins("crm", "ref.LEAD_ASSIGN_RULE", "WEB", "ACTIVE", null, "{\"owners\":\"a,b\",\"sequence\":1,\"capacity\":5}"));
            refused("a rule without owners", "leadassignrule_shape", ins("crm", "ref.LEAD_ASSIGN_RULE", "NOOWN", "ACTIVE", null, "{\"sequence\":1}"));
            refused("a rule with a negative capacity", "leadassignrule_shape", ins("crm", "ref.LEAD_ASSIGN_RULE", "NEG", "ACTIVE", null, "{\"owners\":\"a\",\"sequence\":1,\"capacity\":-1}"));
        });

        step("sd V4: credit risk classes are checked", () -> {
            pg.run(ins("sd", "ref.CREDIT_RISK_CLASS", "A", "ACTIVE", null, "{\"name\":\"Class A\",\"maxLimit\":5000000,\"reviewMonths\":12,\"maxOverdueDays\":30}"));
            refused("a class without a name", "record_credit_risk_class_shape", ins("sd", "ref.CREDIT_RISK_CLASS", "NONAME", "ACTIVE", null, "{\"maxLimit\":1}"));
            refused("a class with a negative cap", "record_credit_risk_class_shape", ins("sd", "ref.CREDIT_RISK_CLASS", "NEG", "ACTIVE", null, "{\"name\":\"x\",\"maxLimit\":-1}"));
            refused("a class with review months that is not a number", "record_credit_risk_class_shape", ins("sd", "ref.CREDIT_RISK_CLASS", "TXT", "ACTIVE", null, "{\"name\":\"x\",\"reviewMonths\":\"often\"}"));
        });

        step("the real Jdbc record store runs the forecast report: costs, forecast lines and the one-active rule", () -> {
            pg.begin();
            try {
                RecordStores records = new JdbcRecordStores(new JdbcTemplate());
                Instant now = Instant.parse("2026-11-19T09:30:00Z");
                Map<String, Object> prj = new java.util.LinkedHashMap<>(Map.of("name", "P", "startDate", "2026-11-01", "endDate", "2027-03-31", "costCentre", "CC-PRJ"));
                prj.put("lines", List.of(Map.of("wbs", "1.1", "name", "Build", "leaf", true, "budget", 100_000L), Map.of("wbs", "1.2", "name", "Test", "leaf", true, "budget", 50_000L)));
                records.of("ps").insert(new Doc(0, "PROJECT", "PJ-B1", "1000", "ACTIVE", null, LocalDate.parse("2026-11-01"), "INR", 0, prj, "t", now, "t", now, 0));
                records.of("ps").insert(new Doc(0, "PSCOST", "PC-B1", "1000", "POSTED", null, LocalDate.parse("2026-11-10"), "INR", 60_000L, Map.of("project", "PJ-B1", "wbs", "1.1"), "t", now, "t", now, 0));
                ForecastService fc = new ForecastService(records);
                Map<?, ?> t0 = (Map<?, ?>) fc.report("PJ-B1").get("total");
                assertEquals(90_000L, t0.get("etc"));
                Doc f = records.of("ps").insert(new Doc(0, "PSFORECAST", "FC-B1", null, "ACTIVE", null, LocalDate.parse("2026-11-19"), null, 0, Map.of("project", "PJ-B1", "asOf", "2026-11-19", "lines", List.of(Map.of("kind", "COST", "wbs", "1.1", "amount", 70_000L), Map.of("kind", "REVENUE", "amount", 200_000L))), "t", now, "t", now, 0));
                Map<?, ?> t1 = (Map<?, ?>) fc.report("PJ-B1").get("total");
                assertEquals(70_000L + 50_000L, t1.get("etc")); assertEquals(200_000L, t1.get("revenue"));
                records.of("ps").update(f.withStatus("SUPERSEDED"));
                assertEquals(90_000L, ((Map<?, ?>) fc.report("PJ-B1").get("total")).get("etc"));
            } finally { pg.commit(); }
        });
    }
}
