package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiA1Validators;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave A1 Finance and Controlling on a REAL PostgreSQL: every new CHECK constraint, status and unique index of the fi V19 and co V3.. migrations (a good row is accepted, a bad one is refused by the
 * database itself, not only by the application) and the end-to-end reference-data paths through the real stores (validators, audit, change control).
 */
class PostgresA1FinCoTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException e) { pg.rollback(); throw e; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    @Test void waveA1WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave A1 checks against real PostgreSQL");
    }

    /** The statement is refused by the database (a CHECK or unique violation), and the session stays usable. */
    void refused(String why, String sql) {
        try { pg.run(sql); } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("violates check constraint") || m.contains("violates unique constraint") || m.contains("violates foreign key constraint")) return;
            throw new AssertionError("Refused for the wrong reason (" + why + "): " + m);
        }
        throw new AssertionError("PostgreSQL accepted: " + why);
    }

    void accepted(String sql) { pg.run(sql); }

    static String ins(String kind, String number, String status, String json) {
        return "INSERT INTO fi.record (kind, number, status, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', '" + status + "', '" + json.replace("'", "''") + "'::jsonb, 't', now(), 't', now())";
    }

    static String insCo(String kind, String number, String status, String json) { return ins(kind, number, status, json).replace("fi.record", "co.record"); }

    /** The Controlling constraints (co V3 and later): raw rows, so the database itself is shown to refuse them. */
    void coConstraints() {
        step("COST_ELEMENT check: name, category, six-digit ledger account only on primary, valid dates", () -> {
            String ok = "{\"name\":\"Salaries\",\"category\":\"PRIMARY\",\"glAccount\":\"520100\",\"validFrom\":\"2026-04-01\"}";
            accepted(insCo("ref.COST_ELEMENT", "CE1", "ACTIVE", ok));
            accepted(insCo("ref.COST_ELEMENT", "CE2", "ACTIVE", "{\"name\":\"Alloc\",\"category\":\"SECONDARY_ALLOCATION\",\"validFrom\":\"2026-04-01\",\"validTo\":\"2026-04-01\"}"));
            refused("unknown category", insCo("ref.COST_ELEMENT", "CE3", "ACTIVE", ok.replace("PRIMARY", "TERTIARY")));
            refused("bad ledger account", insCo("ref.COST_ELEMENT", "CE4", "ACTIVE", ok.replace("520100", "52")));
            refused("ledger account on a secondary element", insCo("ref.COST_ELEMENT", "CE5", "ACTIVE", ok.replace("PRIMARY", "SECONDARY_ACTIVITY")));
            refused("no name", insCo("ref.COST_ELEMENT", "CE6", "ACTIVE", ok.replace("\"name\":\"Salaries\",", "")));
            refused("valid to before valid from", insCo("ref.COST_ELEMENT", "CE7", "ACTIVE", ok.replace("}", ",\"validTo\":\"2026-01-01\"}")));
            refused("bad date", insCo("ref.COST_ELEMENT", "CE8", "ACTIVE", ok.replace("2026-04-01", "April")));
        });
        step("CC_ASSIGNMENT master fields, CC_CATEGORY, PC_SEGMENT, PC_ATTR, PC_ASSIGNMENT, STAT_KEY checks", () -> {
            accepted(insCo("ref.CC_ASSIGNMENT", "CC1", "ACTIVE", "{\"name\":\"x\",\"lockActual\":\"YES\",\"validFrom\":\"2026-04-01\",\"validTo\":\"2026-12-31\"}"));
            refused("lock flag value", insCo("ref.CC_ASSIGNMENT", "CC2", "ACTIVE", "{\"lockActual\":\"MAYBE\"}"));
            refused("cost centre validity reversed", insCo("ref.CC_ASSIGNMENT", "CC3", "ACTIVE", "{\"validFrom\":\"2026-05-01\",\"validTo\":\"2026-04-01\"}"));
            refused("cost centre validity not a date", insCo("ref.CC_ASSIGNMENT", "CC4", "ACTIVE", "{\"validFrom\":\"soon\"}"));
            accepted(insCo("ref.CC_CATEGORY", "CAT1", "ACTIVE", "{\"name\":\"Delivery\"}"));
            refused("category without name", insCo("ref.CC_CATEGORY", "CAT2", "ACTIVE", "{}"));
            accepted(insCo("ref.PC_SEGMENT", "SEG1", "ACTIVE", "{\"name\":\"Domestic\"}"));
            refused("segment without name", insCo("ref.PC_SEGMENT", "SEG2", "ACTIVE", "{\"name\":\"\"}"));
            accepted(insCo("ref.PC_ATTR", "PC1", "ACTIVE", "{\"name\":\"Delivery\",\"validFrom\":\"2026-04-01\"}"));
            refused("profit centre without valid from", insCo("ref.PC_ATTR", "PC2", "ACTIVE", "{\"name\":\"Delivery\"}"));
            refused("profit centre validity reversed", insCo("ref.PC_ATTR", "PC3", "ACTIVE", "{\"name\":\"x\",\"validFrom\":\"2026-04-01\",\"validTo\":\"2026-03-01\"}"));
            String as = "{\"objectType\":\"ORDER\",\"objectId\":\"IO-1\",\"profitCentre\":\"PC1\",\"validFrom\":\"2026-04-01\"}";
            accepted(insCo("ref.PC_ASSIGNMENT", "A1", "ACTIVE", as));
            refused("unknown object type", insCo("ref.PC_ASSIGNMENT", "A2", "ACTIVE", as.replace("ORDER", "WAREHOUSE")));
            refused("no profit centre", insCo("ref.PC_ASSIGNMENT", "A3", "ACTIVE", as.replace("\"profitCentre\":\"PC1\",", "")));
            accepted(insCo("ref.STAT_KEY", "SK1", "ACTIVE", "{\"name\":\"Headcount\",\"unit\":\"persons\"}"));
            refused("stat key without unit", insCo("ref.STAT_KEY", "SK2", "ACTIVE", "{\"name\":\"Headcount\"}"));
        });
        step("co V5: internal order status and options, order types, report variants", () -> {
            String io = "{\"name\":\"x\",\"validFrom\":\"2026-11-01\",\"validTo\":\"2026-11-30\"}";
            accepted(insCo("INTORDER", "IO1", "TECO", io));
            accepted(insCo("INTORDER", "IO2", "PLANNED", "{\"name\":\"legacy order\"}"));
            refused("unknown order status", insCo("INTORDER", "IO3", "DONE", io));
            refused("order valid to before valid from", insCo("INTORDER", "IO4", "PLANNED", io.replace("2026-11-30", "2026-10-01")));
            refused("order is its own parent", insCo("INTORDER", "IO5", "PLANNED", "{\"parentOrder\":\"IO5\"}"));
            accepted(insCo("ref.ORDER_TYPE", "OT1", "ACTIVE", "{\"name\":\"Marketing\",\"baseType\":\"CAMPAIGN\"}"));
            refused("unknown base type", insCo("ref.ORDER_TYPE", "OT2", "ACTIVE", "{\"name\":\"x\",\"baseType\":\"OTHER\"}"));
            refused("order type without name", insCo("ref.ORDER_TYPE", "OT3", "ACTIVE", "{\"baseType\":\"CAPEX\"}"));
            accepted(insCo("ref.REPORT_VARIANT", "RV1", "ACTIVE", "{\"name\":\"v\",\"report\":\"LINE_ITEMS\",\"elementFrom\":\"A\",\"elementTo\":\"B\"}"));
            refused("unknown report", insCo("ref.REPORT_VARIANT", "RV2", "ACTIVE", "{\"name\":\"v\",\"report\":\"BALANCE\"}"));
            refused("reversed element range in a variant", insCo("ref.REPORT_VARIANT", "RV3", "ACTIVE", "{\"name\":\"v\",\"report\":\"LINE_ITEMS\",\"elementFrom\":\"Z\",\"elementTo\":\"A\"}"));
        });
        step("co V4: allocation cycle basis and range, sequence, reposting and statistical values", () -> {
            accepted(insCo("ALLOCCYCLE", "C1", "ACTIVE", "{\"name\":\"x\",\"basis\":\"STAT_KEY\",\"statKey\":\"HC\",\"elementFrom\":\"A\",\"elementTo\":\"B\"}"));
            accepted(insCo("ALLOCCYCLE", "C2", "ACTIVE", "{\"name\":\"legacy cycle without any new field\"}"));
            refused("unknown basis", insCo("ALLOCCYCLE", "C3", "ACTIVE", "{\"basis\":\"RANDOM\"}"));
            refused("stat key basis without a key", insCo("ALLOCCYCLE", "C4", "ACTIVE", "{\"basis\":\"STAT_KEY\"}"));
            refused("reversed element range", insCo("ALLOCCYCLE", "C5", "ACTIVE", "{\"elementFrom\":\"Z\",\"elementTo\":\"A\"}"));
            accepted(insCo("ref.ALLOC_SEQUENCE", "SQ1", "ACTIVE", "{\"name\":\"Month end\",\"cycles\":\"ACY-1,ACY-2\"}"));
            refused("sequence without cycles", insCo("ref.ALLOC_SEQUENCE", "SQ2", "ACTIVE", "{\"name\":\"x\"}"));
            String rp = "{\"amount\":100,\"reason\":\"wrong team\",\"fromCostCentre\":\"A\",\"toCostCentre\":\"B\",\"statistical\":\"NO\"}";
            accepted(insCo("COREPOST", "RP1", "POSTED", rp));
            accepted(insCo("COREPOST", "RP2", "DRAFT", rp));
            refused("unknown reposting status", insCo("COREPOST", "RP3", "DONE", rp));
            refused("zero amount", insCo("COREPOST", "RP4", "DRAFT", rp.replace("100", "0")));
            refused("negative amount", insCo("COREPOST", "RP5", "DRAFT", rp.replace("100", "-5")));
            refused("blank reason", insCo("COREPOST", "RP6", "DRAFT", rp.replace("wrong team", " ")));
            refused("statistical flag value", insCo("COREPOST", "RP7", "DRAFT", rp.replace("\"NO\"", "\"MAYBE\"")));
            String sv = "{\"period\":\"2026-11\",\"statKey\":\"HC\"}";
            accepted(insCo("STATVALUES", "SV1", "POSTED", sv));
            refused("unknown values status", insCo("STATVALUES", "SV2", "DONE", sv));
            refused("bad values period", insCo("STATVALUES", "SV3", "DRAFT", sv.replace("2026-11", "2026-00")));
            refused("values without key", insCo("STATVALUES", "SV4", "DRAFT", "{\"period\":\"2026-11\"}"));
        });
        step("ps UTIL_CATEGORY check (V3): name, known class, prefix", () -> {
            String ok = "{\"name\":\"Client\",\"utilClass\":\"BILLABLE\",\"activityPrefix\":\"PJ-\"}";
            accepted(ins("ref.UTIL_CATEGORY", "U1", "ACTIVE", ok).replace("fi.record", "ps.record"));
            refused("unknown class", ins("ref.UTIL_CATEGORY", "U2", "ACTIVE", ok.replace("BILLABLE", "IDLE")).replace("fi.record", "ps.record"));
            refused("no prefix", ins("ref.UTIL_CATEGORY", "U3", "ACTIVE", ok.replace(",\"activityPrefix\":\"PJ-\"", "")).replace("fi.record", "ps.record"));
            refused("no name", ins("ref.UTIL_CATEGORY", "U4", "ACTIVE", ok.replace("\"name\":\"Client\",", "")).replace("fi.record", "ps.record"));
        });
        step("PERIOD_LOCK check and one active lock per company, period and version", () -> {
            String ok = "{\"companyCode\":\"1000\",\"period\":\"2026-10\",\"version\":\"ACTUAL\"}";
            accepted(insCo("ref.PERIOD_LOCK", "PL1", "ACTIVE", ok));
            refused("second active lock of the same period", insCo("ref.PERIOD_LOCK", "PL2", "ACTIVE", ok));
            accepted(insCo("ref.PERIOD_LOCK", "PL3", "INACTIVE", ok));
            accepted(insCo("ref.PERIOD_LOCK", "PL4", "ACTIVE", ok.replace("ACTUAL", "PLAN")));
            refused("month 13", insCo("ref.PERIOD_LOCK", "PL5", "ACTIVE", ok.replace("2026-10", "2026-13")));
            refused("unknown version", insCo("ref.PERIOD_LOCK", "PL6", "ACTIVE", ok.replace("ACTUAL", "BUDGET").replace("2026-10", "2026-09")));
        });
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        AssetEnv.FakeConfig config = new AssetEnv.FakeConfig();
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        tx(() -> ledger.bootstrapIfEmpty());
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));

        // ---- FI V19: constraints ------------------------------------------------------------------------------------------------------------
        step("fi.account.deletion_flag defaults to false and a flagged account must be blocked", () -> {
            assertEquals("f", pg.one("SELECT deletion_flag FROM fi.account WHERE code = '160200'"));
            refused("deletion flag on an active account", "UPDATE fi.account SET deletion_flag = TRUE WHERE code = '160200'");
            accepted("UPDATE fi.account SET active = FALSE, deletion_flag = TRUE WHERE code = '160200'");
            refused("re-activating a flagged account", "UPDATE fi.account SET active = TRUE WHERE code = '160200'");
            accepted("UPDATE fi.account SET active = FALSE, deletion_flag = FALSE WHERE code = '160200'");
            accepted("UPDATE fi.account SET active = TRUE WHERE code = '160200'");
        });

        step("PAYMENT_TERM check: name, whole net days, known baseline, numeric discount basis points", () -> {
            accepted(ins("ref.PAYMENT_TERM", "N30", "ACTIVE", "{\"name\":\"Net 30\",\"netDays\":30,\"baseline\":\"ITEM_DATE\"}"));
            accepted(ins("ref.PAYMENT_TERM", "N45", "ACTIVE", "{\"name\":\"Net 45\",\"netDays\":45,\"discount1Bp\":200}"));
            refused("no name", ins("ref.PAYMENT_TERM", "X1", "ACTIVE", "{\"netDays\":30}"));
            refused("blank name", ins("ref.PAYMENT_TERM", "X2", "ACTIVE", "{\"name\":\" \",\"netDays\":30}"));
            refused("negative days", ins("ref.PAYMENT_TERM", "X3", "ACTIVE", "{\"name\":\"x\",\"netDays\":-1}"));
            refused("fractional days", ins("ref.PAYMENT_TERM", "X4", "ACTIVE", "{\"name\":\"x\",\"netDays\":\"30.5\"}"));
            refused("unknown baseline", ins("ref.PAYMENT_TERM", "X5", "ACTIVE", "{\"name\":\"x\",\"netDays\":30,\"baseline\":\"WEEKDAY\"}"));
            refused("non-numeric discount", ins("ref.PAYMENT_TERM", "X6", "ACTIVE", "{\"name\":\"x\",\"netDays\":30,\"discount1Bp\":\"two\"}"));
        });

        step("HOUSE_BANK and BANK_ACCOUNT checks, including one active bank account per G/L account", () -> {
            accepted(ins("ref.HOUSE_BANK", "HB1", "ACTIVE", "{\"name\":\"Demo Bank\"}"));
            refused("house bank without name", ins("ref.HOUSE_BANK", "HB2", "ACTIVE", "{}"));
            String ok = "{\"glAccount\":\"160200\",\"houseBank\":\"HB1\",\"companyCode\":\"1000\",\"accountNumber\":\"DEMO-0001\",\"currency\":\"INR\",\"accountType\":\"CURRENT\"}";
            accepted(ins("ref.BANK_ACCOUNT", "BA1", "ACTIVE", ok));
            refused("second active account on the same G/L account", ins("ref.BANK_ACCOUNT", "BA2", "ACTIVE", ok.replace("DEMO-0001", "DEMO-0002")));
            accepted(ins("ref.BANK_ACCOUNT", "BA3", "INACTIVE", ok.replace("DEMO-0001", "DEMO-0003")));
            refused("bad G/L account", ins("ref.BANK_ACCOUNT", "BA4", "ACTIVE", ok.replace("160200", "960200")));
            refused("bad account number", ins("ref.BANK_ACCOUNT", "BA5", "ACTIVE", ok.replace("DEMO-0001", "1").replace("160200", "160300")));
            refused("bad currency", ins("ref.BANK_ACCOUNT", "BA6", "ACTIVE", ok.replace("INR", "inr").replace("160200", "160300")));
            refused("bad type", ins("ref.BANK_ACCOUNT", "BA7", "ACTIVE", ok.replace("CURRENT", "JOINT").replace("160200", "160300")));
            refused("no company", ins("ref.BANK_ACCOUNT", "BA8", "ACTIVE", ok.replace("\"companyCode\":\"1000\",", "").replace("160200", "160300")));
        });

        step("ACCOUNT_ALIAS check: numbering and six-digit account", () -> {
            accepted(ins("ref.ACCOUNT_ALIAS", "LEG-1", "ACTIVE", "{\"chart\":\"LEGACY\",\"account\":\"160200\"}"));
            refused("unknown chart", ins("ref.ACCOUNT_ALIAS", "LEG-2", "ACTIVE", "{\"chart\":\"OTHER\",\"account\":\"160200\"}"));
            refused("bad account", ins("ref.ACCOUNT_ALIAS", "LEG-3", "ACTIVE", "{\"chart\":\"GROUP\",\"account\":\"16\"}"));
        });

        step("BANK_MATCH_RULE check: text, category, reason, direction", () -> {
            String ok = "{\"contains\":\"SALARY\",\"category\":\"PAYROLL\",\"reason\":\"payroll batch\",\"direction\":\"OUT\"}";
            accepted(ins("ref.BANK_MATCH_RULE", "R1", "ACTIVE", ok));
            refused("short text", ins("ref.BANK_MATCH_RULE", "R2", "ACTIVE", ok.replace("SALARY", "SA")));
            refused("unknown category", ins("ref.BANK_MATCH_RULE", "R3", "ACTIVE", ok.replace("PAYROLL", "MISC")));
            refused("no reason", ins("ref.BANK_MATCH_RULE", "R4", "ACTIVE", ok.replace(",\"reason\":\"payroll batch\"", "")));
            refused("unknown direction", ins("ref.BANK_MATCH_RULE", "R5", "ACTIVE", ok.replace("OUT", "SIDEWAYS")));
        });

        step("MASTER_CHANGE statuses and the kind it may change", () -> {
            accepted(ins("MASTER_CHANGE", "MC1", "DRAFT", "{\"kind\":\"PAYMENT_TERM\"}"));
            accepted(ins("MASTER_CHANGE", "MC2", "APPLIED", "{\"kind\":\"BANK_ACCOUNT\"}"));
            accepted(ins("MASTER_CHANGE", "MC3", "REJECTED", "{\"kind\":\"HOUSE_BANK\"}"));
            refused("unknown status", ins("MASTER_CHANGE", "MC4", "POSTED", "{\"kind\":\"PAYMENT_TERM\"}"));
            refused("a kind that change control does not cover", ins("MASTER_CHANGE", "MC5", "DRAFT", "{\"kind\":\"ASSET_CLASS\"}"));
        });

        step("fi V20: accrual template options and the posting record", () -> {
            accepted(ins("ref.ACCRUAL_TEMPLATE", "T0", "ACTIVE", "{\"name\":\"legacy template\",\"amount\":100}"));
            accepted(ins("ref.ACCRUAL_TEMPLATE", "T1", "ACTIVE", "{\"interval\":\"QUARTERLY\",\"firstPeriod\":\"2026-04\",\"lastPeriod\":\"2027-03\"}"));
            accepted(ins("ref.ACCRUAL_TEMPLATE", "T2", "ACTIVE", "{\"method\":\"PERCENT_OF_ACCOUNT\",\"basisAccount\":\"520100\",\"percentBp\":250}"));
            accepted(ins("ref.ACCRUAL_TEMPLATE", "T3", "ACTIVE", "{\"method\":\"SPREAD\",\"totalAmount\":1000,\"firstPeriod\":\"2026-04\",\"lastPeriod\":\"2026-06\"}"));
            refused("unknown interval", ins("ref.ACCRUAL_TEMPLATE", "T4", "ACTIVE", "{\"interval\":\"WEEKLY\"}"));
            refused("bad first period", ins("ref.ACCRUAL_TEMPLATE", "T5", "ACTIVE", "{\"firstPeriod\":\"2026-13\"}"));
            refused("last before first", ins("ref.ACCRUAL_TEMPLATE", "T6", "ACTIVE", "{\"firstPeriod\":\"2026-06\",\"lastPeriod\":\"2026-05\"}"));
            refused("unknown method", ins("ref.ACCRUAL_TEMPLATE", "T7", "ACTIVE", "{\"method\":\"RANDOM\"}"));
            refused("percent without base", ins("ref.ACCRUAL_TEMPLATE", "T8", "ACTIVE", "{\"method\":\"PERCENT_OF_ACCOUNT\",\"percentBp\":250}"));
            refused("percent zero", ins("ref.ACCRUAL_TEMPLATE", "T9", "ACTIVE", "{\"method\":\"PERCENT_OF_ACCOUNT\",\"basisAccount\":\"520100\",\"percentBp\":0}"));
            refused("spread without periods", ins("ref.ACCRUAL_TEMPLATE", "T10", "ACTIVE", "{\"method\":\"SPREAD\",\"totalAmount\":1000}"));
            refused("spread without total", ins("ref.ACCRUAL_TEMPLATE", "T11", "ACTIVE", "{\"method\":\"SPREAD\",\"firstPeriod\":\"2026-04\",\"lastPeriod\":\"2026-06\"}"));
            String ok = "{\"period\":\"2026-04\",\"template\":\"T1\",\"entry\":\"JV-1\"}";
            accepted(ins("ACCRUAL_POSTING", "T1-2026-04", "ACTIVE", ok));
            refused("posted twice (same number)", ins("ACCRUAL_POSTING", "T1-2026-04", "ACTIVE", ok));
            refused("posting record not active", ins("ACCRUAL_POSTING", "T1-2026-05", "CLOSED", ok));
            refused("posting record without entry", ins("ACCRUAL_POSTING", "T1-2026-06", "ACTIVE", "{\"period\":\"2026-06\",\"template\":\"T1\"}"));
        });
        step("DUNNING_STATE check: level, date, customer, active only", () -> {
            String ok = "{\"lastLevel\":2,\"lastDate\":\"2026-10-01\",\"customer\":\"C1\"}";
            accepted(ins("DUNNING_STATE", "D1", "ACTIVE", ok));
            refused("level zero", ins("DUNNING_STATE", "D2", "ACTIVE", ok.replace("\"lastLevel\":2", "\"lastLevel\":0")));
            refused("bad date", ins("DUNNING_STATE", "D3", "ACTIVE", ok.replace("2026-10-01", "01/10/2026")));
            refused("no customer", ins("DUNNING_STATE", "D4", "ACTIVE", ok.replace(",\"customer\":\"C1\"", "")));
            refused("not active", ins("DUNNING_STATE", "D5", "CLOSED", ok));
        });

        coConstraints();

        // ---- end to end through the real stores --------------------------------------------------------------------------------------------
        var records2 = records;
        List<RefValidator> validators = new ArrayList<>(List.of(new FiA1Validators.PaymentTermValidator(config), new FiA1Validators.HouseBankValidator(config),
                new FiA1Validators.BankAccountValidator(config, store, records, org), new FiA1Validators.AccountAliasValidator(store)));
        DocEngineImpl engine = new DocEngineImpl(List.of(new FiDocTypes()), List.of(), records2, numbering, links, audit, null, null, md, org, clock);
        ReferenceService refs = new ReferenceService(List.of(new FiDocTypes()), records2, engine, audit, clock, validators);
        var P = com.alphaxine.alphavyne.platform.testsupport.TestEnv.principal("ada.admin", java.util.Set.of("fi.paymentterm.update", "fi.paymentterm.read"), Map.of());

        step("end to end: a payment term is created through the reference service, validated, audited and stored; a bad one changes nothing", () -> {
            Map<String, Object> f = new LinkedHashMap<>(); f.put("name", "Net 60"); f.put("netDays", 60L);
            tx(() -> refs.create("fi", FiA1.PAYMENT_TERM, new Change("N60", true, f), P));
            assertEquals("60", pg.one("SELECT data ->> 'netDays' FROM fi.record WHERE kind = 'ref.PAYMENT_TERM' AND number = 'N60'"));
            long before = Long.parseLong(pg.one("SELECT count(*) FROM fi.record WHERE kind = 'ref.PAYMENT_TERM'"));
            Map<String, Object> bad = new LinkedHashMap<>(); bad.put("name", "Bad"); bad.put("netDays", 30L); bad.put("instalments", "30:4000,60:4000");
            assertThrows(PlatformException.class, () -> tx(() -> refs.create("fi", FiA1.PAYMENT_TERM, new Change("BAD", true, bad), P)));
            assertEquals(before, Long.parseLong(pg.one("SELECT count(*) FROM fi.record WHERE kind = 'ref.PAYMENT_TERM'")));
            assertTrue(audit.events.stream().anyMatch(e -> String.valueOf(e).contains("N60")));
        });

        step("end to end: change control on refuses a direct edit of a payment term", () -> {
            config.values.put(FiA1.CFG_CHANGE_CONTROL, true);
            Map<String, Object> f = new LinkedHashMap<>(); f.put("name", "Net 60 changed"); f.put("netDays", 61L);
            assertThrows(PlatformException.class, () -> tx(() -> refs.update("fi", FiA1.PAYMENT_TERM, "N60", new Change("N60", null, f), P)));
            assertEquals("60", pg.one("SELECT data ->> 'netDays' FROM fi.record WHERE kind = 'ref.PAYMENT_TERM' AND number = 'N60'"));
            tx(() -> refs.update("fi", FiA1.PAYMENT_TERM, "N60", new Change("N60", null, f), P, "CHANGE_REQUEST:MC-1"));
            assertEquals("61", pg.one("SELECT data ->> 'netDays' FROM fi.record WHERE kind = 'ref.PAYMENT_TERM' AND number = 'N60'"));
            config.values.put(FiA1.CFG_CHANGE_CONTROL, false);
        });
    }
}
