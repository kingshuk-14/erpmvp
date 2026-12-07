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
 * Wave 6: the older generic-record kinds that had only in-memory tests, now with the REAL stores on a REAL PostgreSQL: SD export restrictions (SD-011), MM delivery schedules (MM-004),
 * sourcing scheduling agreements and award price conditions (SRC-009, SRC-013), CRM forecast categories and quotas (CRM-001), the HCM career-site public flow (HCM-009); plus the wave 6 builds:
 * customer dunning blocks and the account statement (FI-003) and reservations raised automatically by Plant Maintenance (MM-014).
 */
class PostgresWave6Test {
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

    /** ErpEnv with the career-site hook in front, as the in-memory HcmCareerTest does (the HCM router handles every kind and the first matching hook wins). */
    static final class CareerEnv extends ErpEnv {
        CareerSiteService siteService;
        final CareerPublicService publicService;
        CareerEnv(Parts p) { super(p); publicService = new CareerPublicService(hcmCore); }
        @Override protected void extendHooks(List<DocHook> hooks) {
            siteService = new CareerSiteService(hcmCore);
            hooks.add(0, new DocHook() {
                @Override public String module() { return "hcm"; }
                @Override public String kind() { return "CAREERSITE"; }
                @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return siteService.save(d, by, creating); }
                @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return siteService.act(d, a, p, by); }
            });
        }
    }

    @Test void wave6WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 6 checks against real PostgreSQL");
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rows(Map<String, Object> m, String k) { return (List<Map<String, Object>>) m.get(k); }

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

        // ---- SD-011 export restrictions ----------------------------------------------------------------------------------------------------------------
        java.util.function.Function<String, Doc> order = country -> {
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
            if (country != null) h.put("shipToCountry", country);
            return tx(() -> e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", goods, "qty", 5L, "uom", "EA"))));
        };
        Doc[] reviewed = new Doc[1];
        step("export restrictions: nothing screened without rules, a BLOCK rule refuses confirmation, a REVIEW rule holds delivery until released with a note", () -> {
            assertEquals("CLEARED", tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("XX").number(), "confirm", user)).data().get("exportStatus"));
            tx(() -> e.refs.create("sd", SdExt.EXPORT_RESTRICTION, new ReferenceService.Change("R1", true, Map.of("subjectType", "COUNTRY", "subject", "ZZ", "action", "BLOCK", "reason", "Demo list entry R1")), user));
            PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("zz").number(), "confirm", user)));
            assertTrue(ex.getMessage().contains("Demo list entry R1"), ex.getMessage());
            tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("IN").number(), "confirm", user));
            tx(() -> e.refs.create("sd", SdExt.EXPORT_RESTRICTION, new ReferenceService.Change("R3", true, Map.of("subjectType", "MATERIAL", "subject", goods, "action", "REVIEW", "reason", "Demo review entry")), user));
            Doc o = tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("IN").number(), "confirm", user));
            assertEquals("HOLD", o.data().get("exportStatus"));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.sdFlows.deliveryFromOrder(o.number(), null, null, user)), "delivery is held");
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "export_release", Map.of(), user)), "a review outcome is required");
            Doc rel = tx(() -> e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "export_release", Map.of("note", "Reviewed, licence not required"), user));
            assertEquals("RELEASED", rel.data().get("exportStatus"));
            assertEquals("sales.user", rel.data().get("exportReleasedBy"));
            reviewed[0] = rel;
            tx(() -> e.refs.update("sd", SdExt.EXPORT_RESTRICTION, "R3", new ReferenceService.Change("R3", false, Map.of("subjectType", "MATERIAL", "subject", goods, "action", "REVIEW", "reason", "Demo review entry")), user));
            assertEquals("CLEARED", tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("IN").number(), "confirm", user)).data().get("exportStatus"), "a switched-off rule no longer screens");
        });

        // ---- FI-003: invoices, receipt, statement and dunning blocks ------------------------------------------------------------------------------------
        Doc[] invoices = new Doc[2];
        step("two customer invoices from the released order and a new one (delivery, billing and the FI documents on real PostgreSQL)", () -> {
            Doc d1 = tx(() -> e.sdFlows.deliveryFromOrder(reviewed[0].number(), null, null, user));
            tx(() -> e.act("sd", SdDocTypes.DELIVERY, d1.number(), "post_gi", user));
            Doc b1 = tx(() -> e.sdFlows.billingFromDelivery(d1.number(), null, user));
            invoices[0] = tx(() -> e.act("sd", SdDocTypes.BILLING, b1.number(), "post", user));
            Doc o2 = tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("IN").number(), "confirm", user));
            Doc d2 = tx(() -> e.sdFlows.deliveryFromOrder(o2.number(), null, null, user));
            tx(() -> e.act("sd", SdDocTypes.DELIVERY, d2.number(), "post_gi", user));
            Doc b2 = tx(() -> e.sdFlows.billingFromDelivery(d2.number(), null, user));
            invoices[1] = tx(() -> e.act("sd", SdDocTypes.BILLING, b2.number(), "post", user));
            assertEquals(50_000L, invoices[0].amount());
            assertEquals(50_000L, invoices[1].amount());
        });
        String fi1 = String.valueOf(invoices[0].data().get("fiNumber")), fi2 = String.valueOf(invoices[1].data().get("fiNumber"));
        tx(() -> e.refs.create("fi", "DUNNING_PROCEDURE", new ReferenceService.Change("STD", true, Map.of("name", "Standard")), user));
        tx(() -> e.refs.create("fi", "DUNNING_LEVEL", new ReferenceService.Change("L1", true, Map.of("name", "Reminder", "procedure", "STD", "level", 1L, "daysOverdue", 5L)), user));
        java.util.function.Supplier<Doc> dun = () -> {
            Doc r = tx(() -> e.create("fi", "DUNNINGRUN", ErpEnv.m("companyCode", "1000", "procedure", "STD", "runDate", "2027-01-15"), null));
            return tx(() -> e.act("fi", "DUNNINGRUN", r.number(), "propose", user));
        };
        step("dunning blocks (customer with a lapse date, one invoice) are read from the record store with the date rule and the run reports who was held back and why", () -> {
            Doc p0 = dun.get();
            assertEquals(1, rows(Map.of("n", p0.data().get("notices")), "n").size());
            assertEquals(100_000L, Data.lng(rows(Map.of("n", p0.data().get("notices")), "n").get(0), "overdueAmount"));
            tx(() -> e.refs.create("fi", FiDocTypes.DUNNING_ITEM_BLOCK, new ReferenceService.Change(fi1.replace('/', '-'), true, Map.of("reason", "Short delivery disputed")), user));
            Doc p1 = dun.get();
            assertEquals(50_000L, Data.lng(rows(Map.of("n", p1.data().get("notices")), "n").get(0), "overdueAmount"), "only the undisputed invoice is dunned");
            assertEquals(1, rows(Map.of("n", p1.data().get("blockedItems")), "n").size());
            tx(() -> e.refs.create("fi", FiDocTypes.DUNNING_BLOCK, new ReferenceService.Change(customer, true, Map.of("reason", "Payment promised", "blockedUntil", "2027-01-14")), user));
            assertEquals(1, rows(Map.of("n", dun.get().data().get("notices")), "n").size(), "the customer block ended on 2027-01-14, the run is on the 15th");
            tx(() -> e.refs.update("fi", FiDocTypes.DUNNING_BLOCK, customer, new ReferenceService.Change(customer, true, Map.of("reason", "Payment promised", "blockedUntil", "2027-01-15")), user));
            Doc p2 = dun.get();
            assertTrue(rows(Map.of("n", p2.data().get("notices")), "n").isEmpty());
            assertEquals(1, rows(Map.of("n", p2.data().get("blockedCustomers")), "n").size());
            assertEquals("Payment promised", rows(Map.of("n", p2.data().get("blockedCustomers")), "n").get(0).get("reason"));
        });
        step("the customer account statement on PostgreSQL: balance forward, running balance, open items with days overdue, blocks and the closing check", () -> {
            Doc rc = tx(() -> e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "INR", "amount", 50_000L, "bankReference", "NEFT " + fi2), null));
            tx(() -> e.act("fi", "CUSTRECEIPT", rc.number(), "post", user));
            tx(() -> e.engine.transition("fi", "CUSTRECEIPT", rc.number(), "apply", Map.of("documents", fi2), user));
            Map<String, Object> s = tx(() -> e.statements.statement("1000", customer, null, LocalDate.now()));
            assertEquals(0L, Data.lng(s, "openingBalance"));
            assertEquals(100_000L, Data.lng(s, "totalDebits"));
            assertEquals(-50_000L, Data.lng(s, "totalCredits"));
            assertEquals(50_000L, Data.lng(s, "closingBalance"));
            assertEquals(Boolean.TRUE, s.get("reconciled"));
            assertEquals(3, rows(s, "lines").size());
            assertEquals(50_000L, Data.lng(rows(s, "lines").get(0), "balance"));
            assertEquals(1, rows(s, "openItems").size());
            assertEquals(fi1, rows(s, "openItems").get(0).get("document"));
            assertEquals("2026-12-19", rows(s, "openItems").get(0).get("dueDate"));
            assertEquals(Boolean.TRUE, rows(s, "openItems").get(0).get("dunningBlocked"), "the item block of the earlier step still applies");
            assertEquals("Payment promised", s.get("customerDunningBlock"));
            Map<String, Object> fwd = tx(() -> e.statements.statement("1000", customer, LocalDate.parse("2026-11-25"), LocalDate.now()));
            assertEquals(100_000L, Data.lng(fwd, "openingBalance"));
            assertEquals(50_000L, Data.lng(fwd, "closingBalance"));
        });

        // ---- MM-004 delivery schedules ------------------------------------------------------------------------------------------------------------------
        step("a contract maximum is enforced on orders and schedules, a schedule is released to one order and tracked, all through the real record store", () -> {
            Map<String, Object> data = ErpEnv.m("vendor", vendor, "validFrom", "2026-01-01", "validTo", "2027-12-31", "lines", List.of(ErpEnv.m("lineNo", 1L, "material", goods, "uom", "EA", "price", 4_000L, "maxQty", 100L)));
            tx(() -> records.of("src").insert(new Doc(0, "CONTRACT", "CT-9000001", "1000", "ACTIVE", vendor, LocalDate.parse("2026-01-01"), "INR", 0, data, "test", Instant.now(), "test", Instant.now(), 0)));
            java.util.function.LongFunction<Doc> po = q -> tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(ErpEnv.m("material", goods, "qty", q, "uom", "EA", "unitPrice", 4_000L, "contract", "CT-9000001"))));
            Doc first = po.apply(60);
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> po.apply(50)).getMessage().contains("maximum quantity 100"));
            tx(() -> e.act("mm", MmDocTypes.PO, first.number(), "cancel", user));
            Doc s1 = tx(() -> e.create("mm", MmScheduleTypes.SCHEDULE, ErpEnv.m("companyCode", "1000", "contract", "CT-9000001", "plant", "1010", "docDate", "2026-11-19"),
                    List.of(ErpEnv.m("material", goods, "qty", 30L, "deliveryDate", "2026-11-10"), ErpEnv.m("material", goods, "qty", 20L, "deliveryDate", "2027-01-15"))));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("mm", MmScheduleTypes.SCHEDULE, ErpEnv.m("companyCode", "1000", "contract", "CT-9000001", "plant", "1010", "docDate", "2026-11-19"), List.of(ErpEnv.m("material", goods, "qty", 60L, "deliveryDate", "2027-02-01")))), "50 scheduled + 60 > 100");
            Doc ord = tx(() -> e.scheduleFlows.release(s1.number(), user));
            assertEquals(2, Data.lines(ord.data()).size());
            assertEquals("RELEASED", e.engine.get("mm", MmScheduleTypes.SCHEDULE, s1.number(), user).status());
            assertEquals(ord.number(), Data.str(e.engine.get("mm", MmScheduleTypes.SCHEDULE, s1.number(), user).data(), "po"));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.scheduleFlows.release(s1.number(), user)), "released once");
            tx(() -> e.act("mm", MmDocTypes.PO, ord.number(), "release", user));
            Map<String, Object> st = tx(() -> e.contractConsumption.status("CT-9000001"));
            assertEquals(50_000L, Data.lng(rows(st, "lines").get(0), "orderedMilli"));
            assertEquals(2, rows(st, "openDeliveries").size());
        });

        // ---- SRC-009 / SRC-013 scheduling agreement and award hand-off ----------------------------------------------------------------------------------
        step("a scheduling agreement releases its due schedule lines once, and an award leaves one price condition and vendor purchasing data (repeat changes nothing)", () -> {
            SrcCloseEnv s = new SrcCloseEnv(parts);
            String v = tx(() -> s.partner("VENDOR")), steel = tx(() -> s.material("Steel", "KG"));
            Doc c = tx(() -> s.engine.create("src", SrcDocTypes.CONTRACT, ErpEnv.m("companyCode", "1000", "vendor", v, "currency", "INR", "docDate", "2026-11-19", "validFrom", "2026-11-01", "validTo", "2027-12-31", "kind", "SCHEDULING_AGREEMENT"),
                    List.of(ErpEnv.m("material", steel, "uom", "KG", "price", 4_800L, "maxQty", 100)), s.user));
            Doc sa = tx(() -> s.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "activate", Map.of(), s.approver));
            tx(() -> s.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2026-12-01", "qty", 40), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-01-15", "qty", 40), s.user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> s.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-02-01", "qty", 30), s.user)), "100 is the maximum");
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> s.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-11-30"), s.user)), "nothing is due yet");
            Doc po = tx(() -> s.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-12-31"), s.user));
            assertEquals(1, Data.lines(po.data()).size());
            assertEquals(192_000L, po.amount());
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> s.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-12-31"), s.user)), "released once");
            assertEquals("2027-01-15", Data.str(Data.lines(tx(() -> s.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2027-01-31"), s.user)).data()).get(0), "deliveryDate"));

            Doc rfq = tx(() -> s.engine.create("src", SrcDocTypes.RFQ, ErpEnv.m("companyCode", "1000", "plant", "1010", "title", "Steel", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(ErpEnv.m("material", steel, "qty", 100, "uom", "KG")), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), s.user));
            Doc bid = tx(() -> s.engine.create("src", SrcDocTypes.BID, ErpEnv.m("rfq", rfq.number(), "companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 14, "paymentTerms", "Net 45"), List.of(ErpEnv.m("rfqLine", 1L, "unitPrice", 4_700L)), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), s.user));
            tx(() -> s.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", bid.number(), "contractValidTo", "2027-12-31", "justification", "single bid"), s.user));
            var h = tx(() -> s.handoff.handOff(rfq.number(), s.user));
            assertEquals(1, h.priceConditions().size());
            Doc pc = h.priceConditions().get(0);
            assertEquals(4_700L, Data.lng(pc.data(), "unitPrice"));
            assertEquals("AWARD", Data.str(pc.data(), "source"));
            assertEquals("Net 45", Data.str(h.vendorData().data(), "paymentTerms"));
            var again = tx(() -> s.handoff.handOff(rfq.number(), s.user));
            assertTrue(again.alreadyDone());
            assertEquals(pc.number(), again.priceConditions().get(0).number());
            Doc manual = tx(() -> s.engine.create("mm", MmAwardTypes.PRICECOND, ErpEnv.m("companyCode", "1000", "vendor", v, "material", steel, "currency", "INR", "unitPrice", 4_600L, "validFrom", "2026-11-19", "validTo", "2027-06-30"), List.of(ErpEnv.m("fromQty", 500, "unitPrice", 4_300L)), s.user));
            assertEquals("MANUAL", Data.str(manual.data(), "source"));
            assertEquals(4_300L, ((Number) tx(() -> s.handoff.priceFor(v, steel, 600, null, LocalDate.parse("2026-11-19"), s.user)).get("unitPrice")).longValue(), "the quantity scale applies");
            assertTrue(tx(() -> s.handoff.priceFor(v, steel, 10, "1010", LocalDate.parse("2028-01-01"), s.user)).isEmpty(), "expired");
        });

        // ---- CRM-001 forecast categories and quotas ----------------------------------------------------------------------------------------------------
        step("forecast categories follow the stage probability unless set by hand, and quota attainment per month reads the quota records (hand-computed)", () -> {
            for (Object[] st : new Object[][] {{"PROSPECTING", 1000L}, {"PROPOSAL", 5000L}, {"NEGOTIATION", 7500L}})
                tx(() -> e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change((String) st[0], true, Map.of("name", st[0] + " (test)", "sequence", 1L, "probabilityBp", st[1])), user));
            config.values.put("crm.forecast.commit_from_bp", 7500L);
            config.values.put("crm.forecast.best_case_from_bp", 5000L);
            java.util.function.Function<Object[], Doc> opp = a -> tx(() -> e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Deal " + a[2], "customer", customer, "stage", a[0], "currency", "INR", "expectedClose", a[1], "estimatedValue", a[2]), null));
            assertEquals("BEST_CASE", e.crmForecast.category(opp.apply(new Object[] {"PROPOSAL", "2026-12-15", 100_000L})));
            assertEquals("COMMIT", e.crmForecast.category(opp.apply(new Object[] {"NEGOTIATION", "2026-12-20", 60_000L})));
            assertEquals("PIPELINE", e.crmForecast.category(opp.apply(new Object[] {"PROSPECTING", "2026-12-28", 40_000L})));
            Doc won = opp.apply(new Object[] {"NEGOTIATION", "2026-11-25", 30_000L});
            tx(() -> e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, won.number(), "win", Map.of(), user));
            tx(() -> e.refs.create("crm", CrmDocTypes.QUOTA, new ReferenceService.Change("SALES-2026-11", true, Map.of("owner", "sales.user", "period", "2026-11", "currency", "INR", "amount", 100_000L)), user));
            tx(() -> e.refs.create("crm", CrmDocTypes.QUOTA, new ReferenceService.Change("SALES-2026-12", true, Map.of("owner", "sales.user", "period", "2026-12", "currency", "INR", "amount", 200_000L)), user));
            Map<String, Object> r = tx(() -> e.crmForecast.attainment("2026-11", "2026-12", user));
            Map<String, Object> nov = rows(r, "rows").get(0), dec = rows(r, "rows").get(1);
            assertEquals(100_000L, Data.lng(nov, "quota"));
            assertEquals(30_000L, Data.lng(nov, "won"));
            assertEquals(3_000L, Data.lng(nov, "attainmentBp"));
            assertEquals(200_000L, Data.lng(dec, "quota"));
            assertEquals(60_000L, Data.lng(dec, "commit"));
            assertEquals(100_000L, Data.lng(dec, "bestCase"));
            assertEquals(40_000L, Data.lng(dec, "pipeline"));
            tx(() -> e.refs.update("crm", CrmDocTypes.QUOTA, "SALES-2026-12", new ReferenceService.Change("SALES-2026-12", false, Map.of("owner", "sales.user", "period", "2026-12", "currency", "INR", "amount", 200_000L)), user));
            assertEquals(0L, Data.lng(rows(tx(() -> e.crmForecast.attainment("2026-12", "2026-12", user)), "rows").get(0), "quota"), "an inactive quota is not added");
        });

        // ---- HCM-009 career site and public applications ----------------------------------------------------------------------------------------------
        step("the career site publishes, the public page lists only whitelisted fields of posted jobs, and an application creates one candidate and one application and is idempotent", () -> {
            CareerEnv c = new CareerEnv(parts);
            List<Map<String, Object>> sections = List.of(ErpEnv.m("type", "HERO", "title", "Join us", "body", "We make pumps."), ErpEnv.m("type", "JOBS", "title", "Open roles"));
            Doc site = tx(() -> c.create("hcm", "CAREERSITE", ErpEnv.m("name", "Acme Careers (demo)", "companyCode", "1000", "slug", "acme-careers", "headline", "Build things that last", "brandColor", "#1a4d7c", "contactEmail", "people@example.invalid",
                    "privacyNotice", "Demo privacy notice.", "consentText", "I agree that my data is processed for this application."), sections));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> c.create("hcm", "CAREERSITE", ErpEnv.m("name", "Dup", "companyCode", "1000", "slug", "acme-careers", "headline", "H"), sections)), "address name unique");
            assertThrows(PlatformException.NotFound.class, () -> tx(() -> c.publicService.page("acme-careers", null)), "a draft is not visible");
            tx(() -> c.engine.transition("hcm", "CAREERSITE", site.number(), "publish", Map.of(), c.user));
            Doc boss = tx(() -> c.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Hiring manager (demo)", "companyCode", "1000", "costCentre", "CC-1", "position", "Lead", "employmentType", "PERMANENT", "joiningDate", "2025-04-01"), null));
            java.util.function.BiFunction<String, Boolean, Doc> job = (title, onSite) -> {
                Doc r = tx(() -> c.create("hcm", "REQUISITION", ErpEnv.m("title", title, "companyCode", "1000", "costCentre", "CC-1", "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT", "justification", "internal only reason"), null));
                tx(() -> c.engine.transition("hcm", "REQUISITION", r.number(), "submit", Map.of(), c.user));
                tx(() -> c.engine.transition("hcm", "REQUISITION", r.number(), "approve", Map.of(), c.approver));
                return tx(() -> c.engine.transition("hcm", "REQUISITION", r.number(), "post", onSite ? ErpEnv.m("careerSite", true) : ErpEnv.m("internal", true), c.user));
            };
            Doc posted = job.apply("Pump engineer", true);
            job.apply("Internal-only role", false);
            Map<String, Object> page = tx(() -> c.publicService.page("acme-careers", null));
            @SuppressWarnings("unchecked") List<Map<String, Object>> jobs = (List<Map<String, Object>>) rows(page, "sections").stream().filter(x -> "JOBS".equals(x.get("type"))).findFirst().orElseThrow().get("jobs");
            assertEquals(1, jobs.size(), "only requisitions posted to the career site are listed");
            assertEquals(posted.number(), jobs.get(0).get("id"));
            assertEquals(Set.of("id", "title", "employmentType"), jobs.get(0).keySet());
            assertTrue(!page.toString().contains("internal only reason"));
            java.util.function.Function<String, Map<String, Object>> form = email -> new LinkedHashMap<>(ErpEnv.m("requisition", posted.number(), "name", "Asha Verma", "email", email, "phone", "+91 98765 43210", "coverNote", "I would love to join.", "consent", true, "website", "", "formAgeMs", 12000L));
            assertTrue(tx(() -> c.publicService.apply("acme-careers", form.apply("Asha.Verma@Example.invalid"), null)).received());
            assertEquals(1, c.hcmCore.all("CANDIDATE").size());
            Doc cand = c.hcmCore.all("CANDIDATE").get(0);
            assertEquals("asha.verma@example.invalid", Data.str(cand.data(), "email"));
            assertEquals("CAREER_SITE", Data.str(cand.data(), "source"));
            assertEquals(1, c.hcmCore.all("APPLICATION").size());
            assertEquals(1, c.hcmCore.byField("APPLICATION", "requisition", posted.number()).size(), "found again through the JSONB filter");
            assertTrue(tx(() -> c.publicService.apply("acme-careers", form.apply("asha.verma@example.invalid"), null)).received(), "a second submission looks the same");
            assertEquals(1, c.hcmCore.all("APPLICATION").size(), "and creates nothing");
            Map<String, Object> bad = form.apply("x@example.invalid"); bad.put("consent", false);
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> c.publicService.apply("acme-careers", bad, null)));
            assertEquals(1, c.hcmCore.all("CANDIDATE").size(), "a rejected form stores nothing");
        });

        // ---- MM-014 reservations raised by Plant Maintenance --------------------------------------------------------------------------------------------
        step("a released maintenance order reserves its spares in Materials, a second one gets the rest and a shortfall note, issuing consumes the reservation and a cancel releases it", () -> {
            tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MNT", true, Map.of("name", "Maintenance", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), user));
            config.values.put("pm.reservation.auto", true);
            Doc eq = tx(() -> e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Cooling pump (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "meterUnit", "hours"), null));
            java.util.function.LongFunction<Doc> mo = q -> tx(() -> e.create("pm", PmDocTypes.ORDER, ErpEnv.m("equipment", eq.number(), "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "type", "CORRECTIVE", "description", "Replace bearing (pg)", "plannedDate", "2026-11-20"),
                    List.of(ErpEnv.m("material", spare, "qty", q, "uom", "EA"))));
            Doc o1 = mo.apply(60), o2 = mo.apply(60);
            tx(() -> e.act("pm", PmDocTypes.ORDER, o1.number(), "release", user));
            Doc r1 = e.engine.get("pm", PmDocTypes.ORDER, o1.number(), user);
            String res1 = Data.str(r1.data(), "reservation");
            Doc d1 = records.of("mm").find(MmDocTypes.RESV, res1).orElseThrow();
            assertEquals("OPEN", d1.status());
            assertEquals("MAINTENANCE_ORDER", Data.str(d1.data(), "costObjectType"));
            assertEquals(Boolean.TRUE, d1.data().get("auto"));
            assertEquals(40_000L, e.stock.atp(spare, "1010"), "100 in stock less the 60 earmarked");
            tx(() -> e.act("pm", PmDocTypes.ORDER, o2.number(), "release", user));
            Doc r2 = e.engine.get("pm", PmDocTypes.ORDER, o2.number(), user);
            assertEquals(20_000L, Data.lng(rows(Map.of("l", r2.data().get("reservationShortfall")), "l").get(0), "qtyMilli"), "40 of the 60 were still free");
            assertEquals(0L, e.stock.atp(spare, "1010"));
            tx(() -> e.act("pm", PmDocTypes.ORDER, o1.number(), "issue_parts", user));
            assertEquals("ISSUED", records.of("mm").find(MmDocTypes.RESV, res1).orElseThrow().status(), "issuing consumed the reservation");
            assertTrue(links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_RESV", res1), 20).stream().anyMatch(l -> l.target().type().equals("PM_ORDER")), "document flow reservation to order");
            tx(() -> e.act("pm", PmDocTypes.ORDER, o2.number(), "cancel", user));
            assertEquals("CANCELLED", records.of("mm").find(MmDocTypes.RESV, Data.str(r2.data(), "reservation")).orElseThrow().status());
            assertEquals(0L, e.stock.reservedMilli(spare, "1010", null));
            ReservationApi api = e.reservationService;
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> api.reserve(new ReservationApi.Request("MAINTENANCE_ORDER", "MO-9999999", "1000", "1010", null, LocalDate.parse("2026-11-30"), List.of(new ReservationApi.Line(spare, 1_000)), null), "tester")));
        });
    }
}
