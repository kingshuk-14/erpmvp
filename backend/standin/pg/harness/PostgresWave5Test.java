package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiPayRunHook;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MovementService;
import com.alphaxine.alphavyne.mm.internal.service.PurchaseRules;
import com.alphaxine.alphavyne.mm.internal.service.ReceivingService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave 5 HCM kinds (country data, outbound requests, nurturing, time-clock punches, labour hours, workforce demand, equity events, payroll structure posting through real FI) and CRM ticket internal notes with the REAL stores on a REAL PostgreSQL. */
class PostgresWave5Test {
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

    @Test void wave5WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 5 checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, det);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));

        // the product registers the CRM ticket-message hook (sender AGENT / INTERNAL); the portal shows only messages with an explicit customer-visible sender (WP-13)
        ErpEnv e = new ErpEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig())) {
            @Override protected void extendHooks(List<com.alphaxine.alphavyne.platform.records.api.DocHook> hooks) { hooks.add(new com.alphaxine.alphavyne.crm.internal.service.CrmExtHooks.TicketMessageHook(records)); }
        };
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        var user = e.user;
        var approver = e.approver;
        String[] emp = new String[1];

        step("country data fields are validated, stored as nested JSON and found again through the JSONB filters", () -> {
            tx(() -> e.refs.create("hcm", "COUNTRY_FIELD", new ReferenceService.Change("ZZ-REG", true, Map.of("country", "ZZ", "key", "REG_NO", "label", "Registration number (pg demo)", "required", true, "pattern", "[A-Z]{3}[0-9]{4}", "confidential", true)), user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Bad (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-01-01", "workCountry", "ZZ", "countryData", "REG_NO=abc"), null)), "format");
            Doc d = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Zoe (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-01-01", "workCountry", "ZZ", "grade", "G2", "countryData", "REG_NO=ABC1234", "userName", "pgzoe"), null));
            emp[0] = d.number();
            Doc back = e.engine.get("hcm", "EMPLOYEE", d.number(), user);
            assertEquals("ABC1234", ((Map<?, ?>) back.data().get("countryAttributes")).get("REG_NO"));
            assertEquals(1, e.hcmCore.byField("EMPLOYEE", "workCountry", "ZZ").size());
            String hidden = Data.str(e.scope.redact(new Principal("u-nobody", "nobody", "nobody", Set.of("hcm.employee.read"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"))), back).data(), "countryData");
            assertTrue(hidden == null || !hidden.contains("REG_NO"), "confidential field hidden from others");
        });

        step("time-clock punches become a draft timesheet, the approved hours reach the labour API, a night punch is split at midnight", () -> {
            Doc p1 = tx(() -> e.create("hcm", "PUNCH", ErpEnv.m("employee", emp[0], "clockIn", "2026-11-09T09:00", "activity", "PRJ-1"), null));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.create("hcm", "PUNCH", ErpEnv.m("employee", emp[0], "clockIn", "2026-11-09T10:00", "activity", "PRJ-1"), null)), "already clocked in");
            assertEquals(510L, Data.lng(tx(() -> e.engine.transition("hcm", "PUNCH", p1.number(), "clockout", ErpEnv.m("at", "2026-11-09T17:30"), user)).data(), "minutes"));
            Doc p2 = tx(() -> e.create("hcm", "PUNCH", ErpEnv.m("employee", emp[0], "clockIn", "2026-11-10T22:00", "activity", "PRJ-2"), null));
            tx(() -> e.engine.transition("hcm", "PUNCH", p2.number(), "clockout", ErpEnv.m("at", "2026-11-11T02:30"), user));
            Map<String, Object> r = tx(() -> e.punchClock.toTimesheet(emp[0], "2026-11-09", user));
            assertEquals(2L, ((Number) r.get("punchesTransferred")).longValue());
            Doc sheet = e.engine.get("hcm", "TIMESHEET", (String) r.get("timesheet"), user);
            assertEquals(3, Data.lines(sheet.data()).size());
            assertEquals(13_000L, Data.lng(sheet.data(), "totalHoursMilli"));
            assertEquals(r.get("timesheet"), Data.str(e.engine.get("hcm", "PUNCH", p1.number(), user).data(), "transferredTo"));
            tx(() -> e.act("hcm", "TIMESHEET", sheet.number(), "submit", user));
            tx(() -> e.act("hcm", "TIMESHEET", sheet.number(), "approve", approver));
            var hrs = tx(() -> e.labour.approvedHours("PRJ-2", null, null));
            assertEquals(2, hrs.size());
            assertEquals(4_500L, hrs.stream().mapToLong(x -> x.hoursMilli()).sum());
        });

        step("workforce demand and the supply API read positions, incumbents and demand entries", () -> {
            Doc pos = tx(() -> e.create("hcm", "POSITION", ErpEnv.m("title", "Analyst (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "headcount", 3L), null));
            tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Walt (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Analyst", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "positionCode", pos.number()), null));
            tx(() -> e.create("hcm", "DEMAND", ErpEnv.m("companyCode", "1000", "positionCode", pos.number(), "fromDate", "2026-12-01", "toDate", "2028-12-31", "headcount", 5L, "source", "ORDERBOOK", "reference", "SO-pg"), null));
            var sup = tx(() -> e.workforce.supply("1000"));
            assertEquals(1, sup.size());
            assertEquals(5L, sup.get(0).demandHeadcount());
            assertEquals(1L, sup.get(0).filled());
        });

        step("equity events draw down vested options and refuse more than is available", () -> {
            Doc award = tx(() -> e.engine.create("hcm", "EQUITY", ErpEnv.m("employee", emp[0], "awardType", "OPTION", "grantDate", "2025-01-01", "units", 100L, "strikePrice", 1000L, "currency", "INR"),
                    List.of(ErpEnv.m("vestDate", "2025-12-31", "vestUnits", 40L), ErpEnv.m("vestDate", "2026-06-30", "vestUnits", 30L), ErpEnv.m("vestDate", "2027-06-30", "vestUnits", 30L)), user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("hcm", "EQEVENT", ErpEnv.m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 80L), null)));
            tx(() -> e.create("hcm", "EQEVENT", ErpEnv.m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 50L), null));
            var v = tx(() -> e.rewards.vesting(emp[0], java.time.LocalDate.parse("2026-11-19"))).get(0);
            assertEquals(50L, v.get("exercisedOrCancelledUnits"));
            assertEquals(20L, v.get("exercisableUnits"));
        });

        step("nurturing hands consenting candidates to the e-mail channel once and every hand-off is an outbound document with a number", () -> {
            tx(() -> e.refs.create("hcm", "TALENT_POOL", new ReferenceService.Change("ENG", true, Map.of("name", "Engineers (pg)", "scope", "CANDIDATES")), user));
            tx(() -> e.create("hcm", "CANDIDATE", ErpEnv.m("name", "Yes (pg)", "email", "yes@example.invalid", "source", "OTHER", "pool", "ENG", "nurtureConsent", true), null));
            tx(() -> e.create("hcm", "CANDIDATE", ErpEnv.m("name", "No (pg)", "email", "no@example.invalid", "source", "OTHER", "pool", "ENG"), null));
            Doc msg = tx(() -> e.create("hcm", "NURTURE", ErpEnv.m("pool", "ENG", "subject", "News", "body", "Hello {name}"), null));
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> e.act("hcm", "NURTURE", msg.number(), "approve", user)));
            tx(() -> e.act("hcm", "NURTURE", msg.number(), "approve", approver));
            Doc sent = tx(() -> e.act("hcm", "NURTURE", msg.number(), "send", user));
            assertEquals(1L, Data.lng(sent.data(), "recipients"));
            assertEquals(1L, Data.lng(sent.data(), "skippedNoConsent"));
            List<Doc> out = e.hcmCore.byField("OUTBOUND", "channel", "EMAIL");
            assertEquals(1, out.size());
            assertEquals("NOT_TRANSMITTED", Data.str(out.get(0).data(), "delivery"));
            assertEquals("yes@example.invalid", Data.str(out.get(0).data(), "target"));
        });

        step("a payroll run refuses without an engine, and with a signed-off rule set and an engine posts one PAYROLL_POSTING document through real FI", () -> {
            tx(() -> e.refs.create("hcm", "PAY_GROUP", new ReferenceService.Change("PG1", true, Map.of("name", "Monthly (pg demo)", "country", "ZZ", "currency", "INR", "companyCode", "1000", "frequency", "MONTHLY")), user));
            Doc run = tx(() -> e.create("hcm", "PAYRUN", ErpEnv.m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "REGULAR"), null));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.act("hcm", "PAYRUN", run.number(), "calculate", user)), "no engine installed");
            tx(() -> e.refs.create("hcm", "PAY_RULESET", new ReferenceService.Change("ZZ-2", true, Map.of("name", "Signed shell (pg test)", "country", "ZZ", "version", "1", "effectiveFrom", "2026-01-01", "kind", "STATUTORY", "signedOffBy", "Test Professional", "signedOffOn", "2026-10-01")), user));
            com.alphaxine.alphavyne.hcm.api.PayrollEngine engine = req -> List.of(new com.alphaxine.alphavyne.hcm.api.PayrollEngine.ResultLine("EE-1", "CC-OPS", "GROSS", 100_000L), new com.alphaxine.alphavyne.hcm.api.PayrollEngine.ResultLine("EE-2", "CC-OPS", "GROSS", 50_000L));
            var svc = new com.alphaxine.alphavyne.hcm.internal.service.PayrollService(e.hcmCore, List.of(engine), posting, "dev");
            Doc calc = tx(() -> svc.act(e.engine.get("hcm", "PAYRUN", run.number(), user), "calculate", Map.of(), user));
            Doc appr = tx(() -> svc.act(calc, "approve", Map.of(), approver));
            Doc posted = tx(() -> svc.act(appr, "post", Map.of(), approver));
            assertTrue(Data.str(posted.data(), "fiDocument") != null);
            assertEquals(150_000L, PostgresCloseTest.balance(store, "520100"), "salary expense debited through the determination rules");
            assertEquals(-150_000L, PostgresCloseTest.balance(store, "230500"), "salary payable credited");
        });

        step("an internal note on a ticket is kept for staff and left out of the customer's thread", () -> {
            String customer = tx(() -> e.partner("CUSTOMER"));
            var cases = new com.alphaxine.alphavyne.crm.internal.service.CustomerCasesService(e.engine, records, numbering, audit, clock);
            Doc t = tx(() -> e.create("crm", "TICKET", ErpEnv.m("subject", "Broken (pg)", "customer", customer, "priority", "HIGH"), null));
            tx(() -> e.create("crm", "TICKETMSG", ErpEnv.m("ticket", t.number(), "text", "We are sorry."), null));
            tx(() -> e.create("crm", "TICKETMSG", ErpEnv.m("ticket", t.number(), "text", "Check the carrier claim first.", "internal", true), null));
            @SuppressWarnings("unchecked") List<Map<String, Object>> thread = (List<Map<String, Object>>) tx(() -> cases.ticket(customer, t.number())).get("thread");
            assertEquals(1, thread.size());
            assertEquals("We are sorry.", thread.get(0).get("text"));
            assertEquals(2, records.of("crm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("TICKETMSG").data("ticket", t.number())).size(), "staff still have both");
        });
    }
}
