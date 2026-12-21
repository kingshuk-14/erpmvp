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

/** Sourcing and HCM close-out (scheduling agreement, award hand-off, supplier assets; leave accrual, career path, compliance alerts, self-service edit) with the REAL stores on a REAL PostgreSQL. */
class PostgresCloseTest {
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

    @Test void closeOutWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " sourcing and HCM close-out checks against real PostgreSQL");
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

        com.alphaxine.alphavyne.erp.SrcCloseEnv e = new com.alphaxine.alphavyne.erp.SrcCloseEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        var user = e.user;
        var approver = e.approver;
        com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel none = a -> false;

        String vendor = tx(() -> e.partner("VENDOR"));
        String steel = tx(() -> e.material("Steel (pg close)", "KG"));
        String[] sa = new String[1], rfq = new String[1];

        step("a supplier's equipment from Plant Maintenance shows in the supplier 360 and the breakdown is counted", () -> {
            Doc pump = tx(() -> e.create("pm", com.alphaxine.alphavyne.pm.api.PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Pump (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "supplier", vendor), null));
            tx(() -> e.create("pm", com.alphaxine.alphavyne.pm.api.PmDocTypes.NOTIFICATION, ErpEnv.m("equipment", pump.number(), "type", "BREAKDOWN", "description", "Seized (pg)", "priority", "URGENT", "reportedBy", "op"), null));
            Map<String, Object> s = tx(() -> e.insight360.supplier360(vendor));
            assertEquals(1, ((List<?>) s.get("assets")).size());
            assertEquals(1L, s.get("assetBreakdowns"));
        });

        step("a scheduling agreement is scheduled and its due line is released once as a purchase order", () -> {
            Doc c = tx(() -> e.engine.create("src", SrcDocTypes.CONTRACT, ErpEnv.m("companyCode", "1000", "vendor", vendor, "currency", "INR", "docDate", "2026-11-19", "validFrom", "2026-11-01", "validTo", "2027-12-31", "kind", "SCHEDULING_AGREEMENT"),
                    List.of(ErpEnv.m("material", steel, "uom", "KG", "price", 4_800L, "maxQty", 100)), user));
            sa[0] = c.number();
            tx(() -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa[0], "activate", Map.of(), approver));
            tx(() -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa[0], "schedule", ErpEnv.m("material", steel, "deliveryDate", "2026-12-01", "qty", 40), user));
            tx(() -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa[0], "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-01-15", "qty", 40), user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa[0], "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-02-01", "qty", 30), user)), "over the maximum");
            Doc po = tx(() -> e.handoff.releaseSchedule(sa[0], "1010", java.time.LocalDate.parse("2026-12-31"), user));
            assertEquals(192_000L, po.amount());
            assertEquals("2026-12-01", Data.str(Data.lines(po.data()).get(0), "deliveryDate"));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.handoff.releaseSchedule(sa[0], "1010", java.time.LocalDate.parse("2026-12-31"), user)), "released once");
            assertEquals("RELEASED", tx(() -> e.sourcing.schedule(sa[0])).get(0).status());
        });

        step("an award leaves price conditions and vendor purchasing data, once, and the price lookup reads them through the JSONB filters", () -> {
            Doc r = tx(() -> e.engine.create("src", SrcDocTypes.RFQ, ErpEnv.m("companyCode", "1000", "plant", "1010", "title", "Steel (pg)", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(ErpEnv.m("material", steel, "qty", 100, "uom", "KG")), user));
            rfq[0] = r.number();
            tx(() -> e.engine.transition("src", SrcDocTypes.RFQ, rfq[0], "invite", Map.of("vendor", vendor), user));
            tx(() -> e.engine.transition("src", SrcDocTypes.RFQ, rfq[0], "publish", Map.of(), user));
            Doc bid = tx(() -> e.engine.create("src", SrcDocTypes.BID, ErpEnv.m("rfq", rfq[0], "companyCode", "1000", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 14, "paymentTerms", "Net 45"), List.of(ErpEnv.m("rfqLine", 1L, "unitPrice", 4_700L)), user));
            tx(() -> e.engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), user));
            tx(() -> e.engine.transition("src", SrcDocTypes.RFQ, rfq[0], "close", Map.of(), user));
            tx(() -> e.engine.transition("src", SrcDocTypes.RFQ, rfq[0], "award", Map.of("bid", bid.number(), "contractValidTo", "2027-12-31", "justification", "single bid"), user));
            var h = tx(() -> e.handoff.handOff(rfq[0], user));
            assertEquals(1, h.priceConditions().size());
            assertTrue(tx(() -> e.handoff.handOff(rfq[0], user)).alreadyDone());
            assertEquals(4_700L, ((Number) tx(() -> e.handoff.priceFor(vendor, steel, 10, "1010", java.time.LocalDate.parse("2026-11-19"), user)).get("unitPrice")).longValue());
            assertEquals("Net 45", Data.str(h.vendorData().data(), "paymentTerms"));
            assertEquals(List.of(4_700L), tx(() -> e.srcKit.insight().benchmark(steel, 5_000L)).get("awardedPrices"));
        });

        step("the risk refresh job runs through the scheduler and keeps one current snapshot per vendor", () -> {
            tx(() -> e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", vendor, "country", "IN", "financialScore", 80, "esgScore", 80), null, user));
            var job = new com.alphaxine.alphavyne.src.internal.service.SourcingJobs.RiskRefresh(new com.alphaxine.alphavyne.src.internal.service.SourcingJobs(e.srcKit.performance(), clock));
            var sched = new com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler(new com.alphaxine.alphavyne.platform.testsupport.InMemoryClusterLock(), List.of(job), false, "src-risk-refresh", List.of());
            assertEquals(com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler.Outcome.RAN, tx(() -> sched.tick("src-risk-refresh")));
            assertEquals(com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler.Outcome.RAN, tx(() -> sched.tick("src-risk-refresh")));
            assertEquals(1, e.srcKit.core().byField(SrcDocTypes.RISKSNAP, "vendor", vendor).stream().filter(x -> "CURRENT".equals(x.status())).count());
        });

        step("leave accrues monthly, carries unused days over and the calendar lists approved leave", () -> {
            tx(() -> e.refs.create("hcm", "LEAVE_TYPE", new ReferenceService.Change("VAC", true, Map.of("name", "Vacation (pg)", "annualDays", 12L, "accrual", "MONTHLY", "carryOverDays", 3L, "proRata", false, "carryOverExpiryMonths", 0L)), user));
            Doc boss = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Boss (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Head", "employmentType", "PERMANENT", "joiningDate", "2024-01-01", "userName", "pgboss"), null));
            Doc emp = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Staff (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-01-01", "manager", boss.number(), "userName", "pgstaff"), null));
            Doc old = tx(() -> e.create("hcm", "LEAVEREQUEST", ErpEnv.m("employee", emp.number(), "leaveType", "VAC", "fromDate", "2025-06-02", "toDate", "2025-06-06"), null));
            tx(() -> e.act("hcm", "LEAVEREQUEST", old.number(), "submit", user));
            tx(() -> e.act("hcm", "LEAVEREQUEST", old.number(), "approve", approver));
            Map<String, Object> bal = tx(() -> e.people.leaveBalance(emp.number(), 2026));
            @SuppressWarnings("unchecked") Map<String, Object> vac = ((List<Map<String, Object>>) bal.get("rows")).stream().filter(r -> "VAC".equals(r.get("leaveType"))).findFirst().orElseThrow();
            assertEquals("11", vac.get("accrued")); assertEquals(3L, vac.get("carriedIn")); assertEquals("14", vac.get("available"));
            Doc cur = tx(() -> e.create("hcm", "LEAVEREQUEST", ErpEnv.m("employee", emp.number(), "leaveType", "VAC", "fromDate", "2026-11-23", "toDate", "2026-11-24"), null));
            tx(() -> e.act("hcm", "LEAVEREQUEST", cur.number(), "submit", user));
            tx(() -> e.act("hcm", "LEAVEREQUEST", cur.number(), "approve", approver));
            @SuppressWarnings("unchecked") Map<String, Long> away = (Map<String, Long>) tx(() -> e.self.leaveCalendar(user, java.time.LocalDate.parse("2026-11-22"), java.time.LocalDate.parse("2026-11-28"))).get("awayPerDay");
            assertEquals(1L, (long) away.get("2026-11-23"));
        });

        step("career path follows next positions stored on positions; compliance alerts raise one task; self-service edit persists", () -> {
            Doc a = tx(() -> e.create("hcm", "POSITION", ErpEnv.m("title", "Analyst (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "headcount", 3L), null));
            Doc b = tx(() -> e.create("hcm", "POSITION", ErpEnv.m("title", "Senior (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "headcount", 2L), null));
            tx(() -> e.engine.update("hcm", "POSITION", a.number(), ErpEnv.m("title", "Analyst (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "headcount", 3L, "nextPositions", b.number()), null, a.version(), user));
            Doc worker = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Walt (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Analyst", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "positionCode", a.number(), "userName", "pgwalt"), null));
            assertEquals(2, ((List<?>) tx(() -> e.talent.careerPath(worker.number(), 3)).get("nodes")).size());
            tx(() -> e.refs.create("hcm", "COURSE", new ReferenceService.Change("CERT", true, Map.of("name", "Certificate (pg)", "delivery", "SELF_PACED", "validityMonths", 10L)), user));
            tx(() -> e.refs.create("hcm", "COMPLIANCE_RULE", new ReferenceService.Change("PG-CERT", true, Map.of("name", "Everybody (pg)", "course", "CERT", "dueDays", 30L, "warnDays", 30L)), user));
            Doc enr = tx(() -> e.create("hcm", "ENROLMENT", ErpEnv.m("employee", worker.number(), "course", "CERT"), null));
            tx(() -> e.engine.transition("hcm", "ENROLMENT", enr.number(), "complete", ErpEnv.m("completedOn", "2026-02-01"), user));
            Map<String, Object> r1 = tx(() -> e.learning.raiseExpiryAlerts("pg", List.of(none)));
            assertEquals(1L, ((Number) r1.get("raised")).longValue());
            assertEquals(0L, ((Number) tx(() -> e.learning.raiseExpiryAlerts("pg", List.of(none))).get("raised")).longValue());
            Principal u = new Principal("u-pgwalt", "pgwalt", "Walt", user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
            tx(() -> e.self.updateContact(u, ErpEnv.m("phone", "+91 98300 00000")));
            assertEquals("+91 98300 00000", Data.str(e.engine.get("hcm", "EMPLOYEE", worker.number(), user).data(), "phone"));
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
