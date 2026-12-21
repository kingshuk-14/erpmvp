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
import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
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
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.service.PredictiveService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave A1 document kinds, statuses, unique indexes and importers against real PostgreSQL: PS (ARCHIVED, one active plan, one active member), CRM (WAITING_CUSTOMER, accounts, team, quotes, renewals), MM (PO change), SD (order change). */
class PostgresWaveA1Test {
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
        System.out.println(steps + " Wave A1 checks against real PostgreSQL");
    }

    @SuppressWarnings("unchecked")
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
        e.ledgerBalance = a -> balance(store, a);
        // each engine call is its own database transaction, exactly as a controller call is
        var user = e.user;

        String vendor = tx(() -> e.partner("VENDOR"));
        String customer = tx(() -> e.partner("CUSTOMER"));
        String goods = tx(() -> e.material("Widget (pg o2c)", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));

        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MKT", true, Map.of("name", "Marketing (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        e.p.config().values.putAll(allDefaults());
        e.p.config().values.put("mm.po.amend_enabled", true);
        e.p.config().values.put("sd.order.amend_enabled", true);
        tx(() -> e.refs.create("crm", com.alphaxine.alphavyne.crm.api.CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change("PROPOSAL", true, Map.of("name", "Proposal (pg)", "sequence", 1L, "probabilityBp", 5000L)), user));
        String vendor2 = tx(() -> e.partner("VENDOR"));
        String steel = tx(() -> e.material("Steel (pg a1)", "EA"));

        step("PS: project ARCHIVED status, one active plan per purpose and one active member per role in the database", () -> {
            Doc p = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "A1 (pg)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(ErpEnv.m("wbs", "1", "name", "Works", "budget", 100_000L))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, p.number(), "release", user));
            tx(() -> e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "close", Map.of("overrideReason", "pg test"), user));
            assertEquals("ARCHIVED", tx(() -> e.act("ps", PsDocTypes.PROJECT, p.number(), "archive", user)).status());
            Doc q = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "A1b (pg)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(ErpEnv.m("wbs", "1", "name", "Works", "budget", 100_000L))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, q.number(), "release", user));
            tx(() -> e.create("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.MEMBER, ErpEnv.m("project", q.number(), "user", "pm.one", "role", "MANAGER"), null));
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("ps").insert(new Doc(0, com.alphaxine.alphavyne.ps.api.PsA1Types.MEMBER, "TM-DUP", null, "ACTIVE", null, null, null, 0, ErpEnv.m("project", q.number(), "user", "pm.one", "role", "MANAGER"), "t", Instant.now(clock), "t", Instant.now(clock), 0))), "unique active membership");
            Doc a = tx(() -> e.create("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN, ErpEnv.m("project", q.number(), "purpose", "PLAN"), List.of(ErpEnv.m("wbs", "1", "kind", "COST", "costElement", "Subcontract (pg)", "period", "2026-11", "amount", 10_000L))));
            tx(() -> e.act("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN, a.number(), "activate", user));
            Doc b = tx(() -> e.create("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN, ErpEnv.m("project", q.number(), "purpose", "PLAN"), List.of(ErpEnv.m("wbs", "1", "kind", "COST", "costElement", "Subcontract (pg)", "period", "2026-12", "amount", 20_000L))));
            tx(() -> e.act("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN, b.number(), "activate", user));
            assertEquals("SUPERSEDED", tx(() -> e.engine.get("ps", com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN, a.number(), user)).status());
        });

        String[] acct = new String[1];
        step("CRM: account, team owner and renewal uniqueness, ticket WAITING_CUSTOMER and routing, quote versions", () -> {
            Doc ac = tx(() -> e.create("crm", CrmA1Types.ACCOUNT, ErpEnv.m("customer", customer), null));
            acct[0] = ac.number();
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("crm").insert(new Doc(0, CrmA1Types.ACCOUNT, "AC-DUP", null, "PROSPECT", customer, null, null, 0, ErpEnv.m("customer", customer), "t", Instant.now(clock), "t", Instant.now(clock), 0))), "one account per customer");
            tx(() -> e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", customer, "user", "rep.one", "role", "OWNER"), null));
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("crm").insert(new Doc(0, CrmA1Types.ACCOUNT_TEAM, "AT-DUP", null, "ACTIVE", customer, null, null, 0, ErpEnv.m("customer", customer, "user", "rep.two", "role", "OWNER"), "t", Instant.now(clock), "t", Instant.now(clock), 0))), "one active owner");
            tx(() -> e.refs.create("crm", CrmA1Types.QUEUE, new ReferenceService.Change("L1", true, Map.of("name", "L1 (pg)", "members", "agent.a, agent.b", "strategy", "LEAST_LOADED", "escalateTo", "lead.one")), user));
            e.p.config().values.put("crm.ticket.auto_route", true);
            Doc t = tx(() -> e.create("crm", CrmDocTypes.TICKET, ErpEnv.m("subject", "Down (pg)", "customer", customer, "priority", "HIGH", "queue", "L1"), null));
            assertEquals("agent.a", Data.str(t.data(), "assignee"));
            tx(() -> e.act("crm", CrmDocTypes.TICKET, t.number(), "start", user));
            assertEquals("WAITING_CUSTOMER", tx(() -> e.act("crm", CrmDocTypes.TICKET, t.number(), "wait", user)).status());
            assertEquals("IN_PROGRESS", tx(() -> e.act("crm", CrmDocTypes.TICKET, t.number(), "resume", user)).status());
            Doc esc = tx(() -> e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "escalate", Map.of("reason", "pg"), user));
            assertEquals("IN_PROGRESS", esc.status()); assertEquals("lead.one", Data.str(esc.data(), "assignee"));
            Doc opp = tx(() -> e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Deal (pg)", "customer", customer, "stage", "PROPOSAL", "currency", "INR", "estimatedValue", 1L, "renewalOf", "SUB-PG-1"), null));
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("crm").insert(new Doc(0, CrmDocTypes.OPPORTUNITY, "OP-DUP", null, "OPEN", customer, null, "INR", 0, ErpEnv.m("renewalOf", "SUB-PG-1"), "t", Instant.now(clock), "t", Instant.now(clock), 0))), "one open renewal per source");
            Doc q1 = tx(() -> e.create("crm", CrmA1Types.QUOTE, ErpEnv.m("opportunity", opp.number(), "discountBp", 500L), List.of(ErpEnv.m("description", "Support", "qty", 2L, "unitPrice", 50_000L))));
            assertEquals(95_000L, q1.amount());
            Doc q2 = tx(() -> e.create("crm", CrmA1Types.QUOTE, ErpEnv.m("opportunity", opp.number()), List.of(ErpEnv.m("description", "Support", "qty", 1L, "unitPrice", 40_000L))));
            assertEquals(2L, Data.lng(q2.data(), "version"));
            assertEquals("SUPERSEDED", tx(() -> e.engine.get("crm", CrmA1Types.QUOTE, q1.number(), user)).status());
            Doc ent = tx(() -> e.create("crm", CrmA1Types.ENTITLEMENT, ErpEnv.m("customer", customer, "validFrom", "2026-01-01", "validTo", "2026-12-31", "hoursBucketMinutes", 60L), null));
            assertEquals(0L, Data.lng(ent.data(), "minutesUsed"));
            Doc rn = tx(() -> e.create("crm", CrmDocTypes.CONTACT, ErpEnv.m("name", "Contact (pg)", "customer", customer), null));
            assertEquals("ACTIVE", rn.status().equals("ACTIVE") ? "ACTIVE" : rn.status());
        });

        step("CRM custom fields and mass update over JSONB", () -> {
            tx(() -> e.refs.create("crm", CrmA1Types.CUSTOM_FIELD, new ReferenceService.Change("HEADCOUNT", true, Map.of("name", "Headcount", "module", "crm", "docKind", "LEAD", "fieldType", "NUMBER")), user));
            Map<String, Object> h = ErpEnv.m("name", "Lead (pg)", "source", "WEB"); h.put("custom", Map.of("HEADCOUNT", "40"));
            Doc l = tx(() -> e.create("crm", CrmDocTypes.LEAD, h, null));
            assertEquals(40L, Data.lng((Map<String, Object>) l.data().get("custom"), "HEADCOUNT"));
            Map<String, Object> r = tx(() -> e.crmA1Flows.massUpdate(CrmDocTypes.LEAD, List.of(l.number()), "owner", "new.owner", user));
            assertEquals(1, ((List<?>) r.get("changed")).size());
            assertEquals("new.owner", Data.str(tx(() -> e.engine.get("crm", CrmDocTypes.LEAD, l.number(), user)).data(), "owner"));
        });

        step("MM: PO change after release applied to the real record store, version and log kept", () -> {
            tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", steel, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
            Doc po = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor2, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", steel, "qty", 10L, "uom", "EA", "unitPrice", 1_000L))));
            tx(() -> e.act("mm", MmDocTypes.PO, po.number(), "release", user));
            Doc c = tx(() -> e.create("mm", com.alphaxine.alphavyne.mm.api.MmA1Types.POCHANGE, ErpEnv.m("po", po.number(), "reason", "More (pg)"), List.of(ErpEnv.m("lineNo", 1L, "qty", 12L))));
            assertEquals(2_000L, Data.lng(c.data(), "valueDelta"));
            assertEquals("APPLIED", tx(() -> e.act("mm", com.alphaxine.alphavyne.mm.api.MmA1Types.POCHANGE, c.number(), "apply", user)).status());
            Doc after = tx(() -> e.engine.get("mm", MmDocTypes.PO, po.number(), user));
            assertEquals(12_000L, after.amount()); assertEquals(1L, Data.lng(after.data(), "poVersion"));
        });

        step("SD: order change after confirmation on the real record store", () -> {
            tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
            Doc po = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L))));
            tx(() -> e.act("mm", MmDocTypes.PO, po.number(), "release", user));
            Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
            tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", user));
            Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "shipTo", customer), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA", "unitPrice", 10_000L))));
            tx(() -> e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", user));
            Doc c = tx(() -> e.create("sd", com.alphaxine.alphavyne.sd.api.SdA1Types.SOCHANGE, ErpEnv.m("order", o.number(), "reason", "Less (pg)"), List.of(ErpEnv.m("lineNo", 1L, "qty", 8L))));
            assertEquals(-20_000L, Data.lng(c.data(), "valueDelta"));
            tx(() -> e.act("sd", com.alphaxine.alphavyne.sd.api.SdA1Types.SOCHANGE, c.number(), "apply", user));
            Doc after = tx(() -> e.engine.get("sd", SdDocTypes.ORDER, o.number(), user));
            assertEquals(80_000L, after.amount()); assertEquals("OPEN", after.status()); assertEquals(1L, Data.lng(after.data(), "orderVersion"));
        });
    }

    static Map<String, Object> allDefaults() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (var k : new com.alphaxine.alphavyne.crm.internal.config.CrmA1Config().keys()) m.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmA1Config().keys()) m.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.sd.internal.config.SdA1Config().keys()) m.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.ps.internal.config.PsA1Config().keys()) m.put(k.key(), k.defaultValue());
        return m;
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
