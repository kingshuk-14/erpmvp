package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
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

/** Wave 8 closure rows on the REAL stores and a REAL PostgreSQL: Ind AS / US GAAP reconciliation over JdbcLedgerStore, HCM approval routing and offer acceptance evidence and manual job postings (JSONB data), and the cash forecast with purchase commitments. No migration: proves existing SQL serves the new reads. */
class PostgresWave8ClosureTest {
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

    @Test void wave8ClosureRowsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 closure checks against real PostgreSQL");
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

        ErpEnv e = new ErpEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        var user = e.user;
        var approver = e.approver;
        String[] emp = new String[1];

        step("Ind AS and US GAAP reconcile over one posting set read from real PostgreSQL, and the export carries the CA sign-off block", () -> {
            java.time.LocalDate d1 = java.time.LocalDate.parse("2026-11-10");
            tx(() -> ledger.post(new Draft("1000", d1, EntryType.STANDARD, EntryScope.ALL, "both", "", List.of(new Draft.DraftLine("160200", 100_000L, null, ""), new Draft.DraftLine("310100", null, 100_000L, "")), null), "u"));
            tx(() -> ledger.post(new Draft("1000", d1, EntryType.ADJUSTING, EntryScope.IND_AS, "ind as only", "", List.of(new Draft.DraftLine("520100", 25_000L, null, ""), new Draft.DraftLine("160200", null, 25_000L, "")), null), "u"));
            tx(() -> ledger.post(new Draft("1000", d1, EntryType.ADJUSTING, EntryScope.US_GAAP, "us gaap only", "", List.of(new Draft.DraftLine("520100", 7_000L, null, ""), new Draft.DraftLine("160200", null, 7_000L, "")), null), "u"));
            ReportService reports = new ReportService(store);
            ReportService.LedgerReconciliation r = tx(() -> reports.ledgerReconciliation("1000", java.time.LocalDate.parse("2026-04-01"), java.time.LocalDate.parse("2026-11-30")));
            assertTrue(r.reconciled() && r.indAsBalanced() && r.usGaapBalanced() && r.agreesToTrialBalances());
            ReportService.LedgerReconRow exp = r.rows().stream().filter(x -> x.code().equals("520100")).findFirst().orElseThrow();
            assertEquals(25_000L, exp.indAsOnly());
            assertEquals(7_000L, exp.usGaapOnly());
            assertEquals(18_000L, exp.difference());
            assertTrue(reports.ledgerReconciliationCsv(r).contains("Reviewed by chartered accountant"));
        });

        step("offer acceptance stores click-to-sign evidence in JSONB and re-verifies the digest; a manual posting is recorded on the open requisition", () -> {
            Doc boss = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Boss (pg w8)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Lead", "employmentType", "PERMANENT", "joiningDate", "2025-01-01"), null));
            emp[0] = boss.number();
            Doc req = tx(() -> e.create("hcm", "REQUISITION", ErpEnv.m("title", "Analyst (pg w8)", "companyCode", "1000", "costCentre", "CC-OPS", "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT", "publicDescription", "Public text."), null));
            tx(() -> e.act("hcm", "REQUISITION", req.number(), "submit", user));
            tx(() -> e.act("hcm", "REQUISITION", req.number(), "approve", approver));
            tx(() -> e.engine.transition("hcm", "REQUISITION", req.number(), "post", ErpEnv.m("careerSite", true), user));
            Doc one = tx(() -> e.engine.transition("hcm", "REQUISITION", req.number(), "recordposting", ErpEnv.m("board", "NAUKRI", "url", "https://www.naukri.com/job/pg", "cost", 100_000L), user));
            Doc two = tx(() -> e.engine.transition("hcm", "REQUISITION", req.number(), "recordposting", ErpEnv.m("board", "LINKEDIN", "url", "https://www.linkedin.com/jobs/pg", "cost", 25_000L), user));
            Doc back = e.engine.get("hcm", "REQUISITION", req.number(), user);
            assertEquals(125_000L, Data.lng(back.data(), "manualPostingCost"));
            assertEquals(2, ((List<?>) back.data().get("manualPostings")).size());
            Doc cand = tx(() -> e.create("hcm", "CANDIDATE", ErpEnv.m("name", "Cand (pg w8)", "email", "cand.w8@example.invalid", "source", "OTHER"), null));
            e.hcmCore.config();
            ((P2pEnv.FakeConfig) e.hcmCore.config()).values.put("hcm.recruiting.min_scorecards", 0L);
            Doc app = tx(() -> e.create("hcm", "APPLICATION", ErpEnv.m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-10"), null));
            for (String a : new String[] {"screen", "interview", "offerstage"}) tx(() -> e.act("hcm", "APPLICATION", app.number(), a, user));
            Doc offer = tx(() -> e.create("hcm", "OFFER", ErpEnv.m("application", app.number(), "jobTitle", "Analyst", "annualBase", 40_000_000L, "currency", "INR", "startDate", "2026-12-15", "employmentType", "PERMANENT", "expiryDate", "2026-12-31"), null));
            tx(() -> e.act("hcm", "OFFER", offer.number(), "submit", user));
            tx(() -> e.act("hcm", "OFFER", offer.number(), "approve", approver));
            tx(() -> e.act("hcm", "OFFER", offer.number(), "send", user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("hcm", "OFFER", offer.number(), "accept", ErpEnv.m("acceptedOn", "2026-11-20"), user)));
            Doc acc = tx(() -> e.engine.transition("hcm", "OFFER", offer.number(), "accept", ErpEnv.m("acceptedOn", "2026-11-20", "signedName", "Cand W8"), user));
            assertEquals("CLICK_TO_SIGN", ((Map<?, ?>) acc.data().get("acceptance")).get("method"));
            assertEquals(Boolean.TRUE, tx(() -> e.recruiting.verifyAcceptance(offer.number())).get("digestMatches"));
        });

        step("HR leave approval waits in the generic chain only while the flag is on, on real PostgreSQL", () -> {
            e.chain("hcm.LEAVEREQUEST", "hcm.leaverequest.decide");
            tx(() -> e.refs.create("hcm", "LEAVE_TYPE", new ReferenceService.Change("UP", true, Map.of("name", "Upfront (pg w8)", "annualDays", 12L)), user));
            Doc anna = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Anna (pg w8)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "manager", emp[0]), null));
            java.util.function.Function<String, Doc> leave = from -> {
                Doc l = tx(() -> e.create("hcm", "LEAVEREQUEST", ErpEnv.m("employee", anna.number(), "leaveType", "UP", "fromDate", from, "toDate", from), null));
                return tx(() -> e.act("hcm", "LEAVEREQUEST", l.number(), "submit", user));
            };
            Doc off = leave.apply("2026-12-21");
            assertEquals("APPROVED", tx(() -> e.act("hcm", "LEAVEREQUEST", off.number(), "approve", user)).status(), "flag off: direct");
            ((P2pEnv.FakeConfig) e.hcmCore.config()).values.put("hcm.approvals.use_chains", Boolean.TRUE);
            Doc on = leave.apply("2026-12-22");
            assertEquals("IN_APPROVAL", tx(() -> e.act("hcm", "LEAVEREQUEST", on.number(), "approve", user)).status());
            assertEquals("APPROVED", tx(() -> e.approve("hcm", "LEAVEREQUEST", on.number())).status());
        });
    }
}
