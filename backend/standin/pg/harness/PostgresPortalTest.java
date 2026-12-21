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
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.erp.SalesExtEnv;
import com.alphaxine.alphavyne.erp.SrcCloseEnv;
import com.alphaxine.alphavyne.hcm.internal.service.CareerPublicService;
import com.alphaxine.alphavyne.hcm.internal.service.CareerSiteService;
import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import java.time.LocalDate;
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


/**
 * WP-13: the limited customer portal on the REAL stores and a REAL PostgreSQL (psql bridge): flag, allow-list, one-time password, isolation between customers (404),
 * deny-by-default projection of fields that were added to the stored documents, internal ticket notes, audit of every read.
 */
class PostgresPortalTest {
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

    @Test void portalWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " portal checks against real PostgreSQL");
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
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        ErpEnv.Parts parts = new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, config);

        SalesExtEnv e = new SalesExtEnv(parts);
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        var user = e.user;
        String customer = tx(() -> e.partner("CUSTOMER")), vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget", "EA")), spare = tx(() -> e.material("Spare", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        for (String m : new String[] {goods, spare}) tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc po0 = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), ErpEnv.m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po0.number(), "release", user));
        Doc gr0 = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L), ErpEnv.m("poLine", 2L, "qty", 100L))));
        tx(() -> e.act("mm", MmDocTypes.GR, gr0.number(), "post", user));
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));

        String other = tx(() -> e.partner("CUSTOMER"));
        java.util.function.BiFunction<String, Long, Doc> order = (cust, qty) -> tx(() -> e.act("sd", SdDocTypes.ORDER, e.create("sd", SdDocTypes.ORDER,
                ErpEnv.m("companyCode", "1000", "customer", cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", qty, "uom", "EA"))).number(), "confirm", user));
        java.util.function.BiFunction<String, String, Principal> login = (cust, name) -> {
            Doc a = tx(() -> e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", name, "displayName", "Portal " + name, "email", name + "@example.test", "customer", cust), null));
            tx(() -> e.engine.transition("sd", SdExt.CUSTACCT, a.number(), "provision", Map.of("initialPassword", "Cust-Portal-Pw-12345"), user));
            return new Principal("u-" + name, name, name, Set.of(SdExt.PORTAL_ACCESS, SdExt.PORTAL_ORDERS, SdExt.PORTAL_ACCOUNT, SdExt.PORTAL_TICKETS), Map.of());
        };
        Principal[] c = new Principal[2];
        step("flag off and an empty allow-list: no account can be created and the portal is not found", () -> {
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "cust1", "displayName", "C", "email", "c@example.test", "customer", customer), null)));
            assertThrows(PlatformException.NotFound.class, () -> tx(() -> e.portal.orders(new Principal("u", "cust1", "cust1", Set.of(), Map.of()))));
        });
        step("allow-listed customers get accounts; the one-time password gate holds until it is replaced", () -> {
            config.values.put("sd.portal.enabled", true);
            config.values.put("sd.portal.allowed_customers", List.of(customer, other));
            c[0] = login.apply(customer, "cust1");
            c[1] = login.apply(other, "cust2");
            assertEquals(true, tx(() -> e.portal.me(c[0])).get("passwordChangeRequired"));
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> e.portal.orders(c[0])));
            e.logins.replaced.add("cust1");
            e.logins.replaced.add("cust2");
            assertEquals(0, tx(() -> e.portal.orders(c[0])).size());
        });
        Doc[] o = new Doc[2];
        step("each customer sees only its own orders; a foreign or missing order is 404; fields added to the stored document do not reach the customer", () -> {
            o[0] = order.apply(customer, 10L);
            o[1] = order.apply(other, 5L);
            for (Doc d : o) tx(() -> {
                var sdStore = records.of("sd");
                Doc cur = sdStore.find(SdDocTypes.ORDER, d.number()).orElseThrow();
                Map<String, Object> data = new LinkedHashMap<>(cur.data());
                data.put("costValue", "LEAK-cost"); data.put("margin", "LEAK-margin"); data.put("creditLimit", "LEAK-credit"); data.put("secretNewField", "LEAK-new");
                assertTrue(sdStore.update(cur.withData(data)));
            });
            List<Map<String, Object>> mine = tx(() -> e.portal.orders(c[0]));
            assertEquals(List.of(o[0].number()), mine.stream().map(m -> (String) m.get("number")).toList());
            String all = mine.toString() + tx(() -> e.portal.orderDetail(c[0], o[0].number()));
            assertTrue(!all.contains("LEAK") && !all.contains("costValue"), all);
            assertEquals(404, assertThrows(PlatformException.NotFound.class, () -> tx(() -> e.portal.orderDetail(c[0], o[1].number()))).status());
            assertEquals(404, assertThrows(PlatformException.NotFound.class, () -> tx(() -> e.portal.orderDetail(c[0], "SO-NOSUCH"))).status());
        });
        step("tickets: text only, the customer's message is stored on the customer, an internal note never reaches the payload, another customer gets 404", () -> {
            String no = (String) tx(() -> e.portal.raiseTicket(c[0], "Broken", "Two units broken", "HIGH")).get("number");
            tx(() -> e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", no, "text", "SECRET-NOTE", "internal", true), null));
            tx(() -> e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", no, "text", "A replacement is on its way."), null));
            String view = tx(() -> e.portal.replyTicket(c[0], no, "Thanks")).toString();
            assertTrue(!view.contains("SECRET") && view.contains("replacement") && view.contains("Thanks"), view);
            assertEquals(404, assertThrows(PlatformException.NotFound.class, () -> tx(() -> e.portal.ticket(c[1], no))).status());
            assertEquals(3, tx(() -> e.engine.list("crm", CrmDocTypes.TICKETMSG, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.TICKETMSG).data("ticket", no), user)).size(), "staff still see the note");
        });
        step("every read was audited with the account, and taking the customer off the allow-list stops the login at once", () -> {
            assertTrue(audit.count("PORTAL_READ") >= 3, "reads audited: " + audit.count("PORTAL_READ"));
            assertTrue(audit.events.stream().anyMatch(x -> x.action().equals("PORTAL_READ") && o[0].number().equals(x.objectId()) && x.detail().contains("account ")));
            config.values.put("sd.portal.allowed_customers", List.of(other));
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> e.portal.orders(c[0])));
            assertEquals(1, tx(() -> e.portal.orders(c[1])).size());
        });
    }
}
