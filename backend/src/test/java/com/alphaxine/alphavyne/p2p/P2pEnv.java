package com.alphaxine.alphavyne.p2p;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiAssetPermissions;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.FiPayRunHook;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.InventoryInsights;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.mm.internal.service.MovementService;
import com.alphaxine.alphavyne.mm.internal.service.ReservationService;
import com.alphaxine.alphavyne.mm.internal.service.PurchaseRules;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.mm.internal.service.ReceivingService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.src.internal.service.SrcHooks;
import com.alphaxine.alphavyne.src.internal.service.SrcCore;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import com.alphaxine.alphavyne.p2p.FakeLogins;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.qm.internal.service.QualityFactsService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import com.alphaxine.alphavyne.wm.internal.service.WmHooks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Real SRC, MM, WM and Finance services over in-memory stores: no Spring, no database. */
public class P2pEnv {
    public static final class FakeConfig implements ConfigApi {
        public final Map<String, Object> values = new LinkedHashMap<>();
        @Override public Optional<Object> value(String key, String scope) { return Optional.ofNullable(values.get(key)); }
        @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }
        @Override public long number(String key, String scope) { return value(key, scope).map(v -> ((Number) v).longValue()).orElse(0L); }
        @Override public boolean bool(String key, String scope) { return value(key, scope).map(Boolean.TRUE::equals).orElse(false); }
        @Override public List<String> stringList(String key, String scope) { return value(key, scope).filter(v -> v instanceof List<?>).map(v -> ((List<?>) v).stream().map(String::valueOf).toList()).orElse(List.of()); }
    }

    public final FiEnv fi;
    public final InMemoryRecordStores records = new InMemoryRecordStores();
    public final NumberingService numbering;
    public final FakeConfig config = new FakeConfig();
    public final WorkflowService workflow;
    public final DocEngineImpl engine;
    public final ReferenceService refs;
    public final ApprovalDecisionService decisions;
    public final SourcingService sourcing;
    public final SrcKit srcKit;
    public final com.alphaxine.alphavyne.src.internal.service.SrcB2Service srcB2;
    public final FakeLogins logins = new FakeLogins();
    /** The clock of sourcing only (auctions, expiries): starts at the shared test time and can be advanced. */
    public final com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock srcClock = new com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock(java.time.Instant.parse("2026-11-19T09:30:00.123456789Z"));
    /** The clock of stock only (batch expiry, ageing): starts at the shared test time and can be advanced. */
    public final com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock stockClock = new com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock(java.time.Instant.parse("2026-11-19T09:30:00.123456789Z"));
    public InventoryInsights insights;
    public final WarehouseService warehouse;
    public final StockService stock;
    public final PurchaseRules rules;
    public final com.alphaxine.alphavyne.mm.internal.service.MmB2Rules b2;
    public final com.alphaxine.alphavyne.mm.internal.service.MmB2Flows b2flows;
    public final com.alphaxine.alphavyne.mm.internal.service.MmB2Docs b2docs;
    public final com.alphaxine.alphavyne.mm.internal.service.PoChangeService poChanges;
    public final ReceivingService receiving;
    public final InvoiceService invoices;
    public final MovementService movements;
    public final ReservationService reservations;
    public final List<CostObjectCheck> costChecks = new ArrayList<>();
    public final PurchasingFlows flows;
    public final PaymentRunService payruns;
    public final Principal buyer, approver, finance;
    public String vendor, vendor2, steel, bolt;

    public P2pEnv() {
        fi = new FiEnv().company("1000", "INR", null, 2026);
        numbering = new NumberingService(new InMemoryNumberRangeStore(), fi.audit);
        List<DocTypeProvider> types = List.of(new FiDocTypes(), new MmDocTypes(), new com.alphaxine.alphavyne.mm.api.MmAwardTypes(), new WmDocTypes(), new SrcDocTypes());
        List<PermissionProvider> perms = List.of(new FiPermissions(), new FiAssetPermissions(), new MmPermissions(), new com.alphaxine.alphavyne.mm.api.MmAwardPermissions(), new com.alphaxine.alphavyne.mm.api.MmB2Permissions(), new WmPermissions(), new SrcPermissions(), new com.alphaxine.alphavyne.src.api.SrcB2Permissions(), new WorkflowPermissions(), new RecordPermissions());
        Set<String> all = new LinkedHashSet<>();
        perms.forEach(p -> p.permissions().forEach(d -> all.add(d.code())));
        buyer = new Principal("u-buyer", "buyer", "Buyer", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        approver = new Principal("u-approver", "approver", "Approver", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        finance = new Principal("u-fin", "fin.user", "Finance", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        OutboxService outbox = new OutboxService(records, new ArrayList<>(), fi.clock);
        workflow = new WorkflowService(records, numbering, fi.audit, fi.clock, perms);
        sourcing = new SourcingService(records, numbering, fi.links, fi.masterData, fi.masterData, config, fi.audit, fi.clock);
        srcKit = SrcKit.build(new SrcCore(records, numbering, config, fi.audit, fi.links, fi.masterData, srcClock), new ProcurementFactsService(records), new QualityFactsService(records, config), logins);
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys().keys()) if (k.defaultValue() != null) config.values.putIfAbsent(k.key(), k.defaultValue());
        srcB2 = new com.alphaxine.alphavyne.src.internal.service.SrcB2Service(srcKit.core());
        sourcing.setB2(srcB2);
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcB2Config().keys()) if (k.defaultValue() != null) config.values.putIfAbsent(k.key(), k.defaultValue());
        warehouse = new WarehouseService(records, numbering, fi.audit, fi.clock);
        stock = new StockService(records, numbering, config, fi.audit, warehouse, stockClock);
        rules = new PurchaseRules(records, fi.org, sourcing, fi.audit, fi.clock);
        b2 = new com.alphaxine.alphavyne.mm.internal.service.MmB2Rules(records, config);
        rules.setB2(b2);
        b2docs = new com.alphaxine.alphavyne.mm.internal.service.MmB2Docs(records, config, rules);
        poChanges = new com.alphaxine.alphavyne.mm.internal.service.PoChangeService(records, config, fi.audit, fi.clock);
        receiving = new ReceivingService(records, fi.posting, fi.links, stock, rules, config, null, new com.alphaxine.alphavyne.mm.internal.service.QualityReceipt(records, stock, config, fi.clock));
        invoices = new InvoiceService(records, fi.posting, fi.links, rules, config, fi.masterData, new com.alphaxine.alphavyne.fi.internal.service.TaxService(records, config), new com.alphaxine.alphavyne.fi.internal.service.GstService(records, config, new com.alphaxine.alphavyne.fi.internal.service.TaxService(records, config), fi.clock));
        reservations = new ReservationService(records, stock, config, fi.org, costChecks, fi.links, numbering, fi.audit, fi.clock);
        receiving.setB2Docs(b2docs); invoices.setB2Docs(b2docs);
        movements = new MovementService(stock, fi.posting, reservations);
        payruns = new PaymentRunService(fi.subledger, fi.posting, config, fi.org, records);
        SrcHooks.Router srcRouter = new SrcHooks.Router(sourcing, srcKit);
        srcRouter.setB2(srcB2);
        List<DocHook> hooks = List.of(srcRouter,
                new WmHooks.BinHook(warehouse), new WmHooks.TaskHook(warehouse),
                new MmHooks.SetupHook(stock), new MmHooks.PrHook(rules, b2), new MmHooks.PoHook(rules, List.of(), b2), new MmHooks.PoChangeHook(poChanges), new MmHooks.B2DocHook(b2docs), new MmHooks.GrHook(receiving), new MmHooks.IvHook(invoices), new MmHooks.MoveHook(movements), new MmHooks.ResvHook(reservations),
                new FiPayRunHook(payruns));
        engine = new DocEngineImpl(types, hooks, records, numbering, fi.links, fi.audit, workflow, outbox, fi.masterData, fi.org, fi.clock);
        b2flows = new com.alphaxine.alphavyne.mm.internal.service.MmB2Flows(engine, b2, fi.clock);
        decisions = new ApprovalDecisionService(workflow, List.of(engine), fi.audit, fi.clock);
        refs = new ReferenceService(types, records, engine, fi.audit, fi.clock);
        insights = new InventoryInsights(records, stock, config, fi.masterData, engine, stockClock);
        flows = new PurchasingFlows(engine, sourcing, sourcing, fi.clock);
        numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "test");
        numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "test");
        numbering.ensureRange(StockService.MATDOC_RANGE, "*", 0, "MD-", 9, "test");
        numbering.ensureRange("SRC_CONTRACT", "*", 0, "CT-", 7, "test");
        for (DocTypeProvider p : types) for (var t : p.docTypes()) numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test");
        for (var k : new MmConfigKeys().keys()) if (k.defaultValue() != null) config.values.putIfAbsent(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmB2Config().keys()) config.values.putIfAbsent(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmA1Config().keys()) config.values.putIfAbsent(k.key(), k.defaultValue());
        config.values.put(MmConfigKeys.PRICE_CONTROL, "MOVING_AVERAGE");
        config.values.put(MmConfigKeys.PRICE_TOL, 0L); config.values.put(MmConfigKeys.VALUE_TOL, 0L); config.values.put(MmConfigKeys.QTY_TOL, 0L); config.values.put(MmConfigKeys.OVER_DELIVERY, 0L);
        config.values.put("fi.ap.payment_terms_days", 30L);
        config.values.put("src.score.weight_price_bp", 6000L); config.values.put("src.score.weight_technical_bp", 3000L); config.values.put("src.score.weight_delivery_bp", 1000L);
        vendor = fi.partner("VENDOR");
        vendor2 = fi.partner("VENDOR");
        steel = fi.masterData.createMaterial(new MasterDataService.MaterialRequest("Steel sheet (test)", "RAW", "KG", null, null), "test").number();
        bolt = fi.masterData.createMaterial(new MasterDataService.MaterialRequest("Bolt M10 (test)", "RAW", "EA", null, null), "test").number();
        for (String c : new String[] {"RM", "FG"}) refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change(c, true, Map.of("name", "Class " + c)), finance);
    }

    public Doc setup(String material, String vclass, String control, Long standard) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", material); h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("currency", "INR"); h.put("valuationClass", vclass);
        if (control != null) h.put("priceControl", control);
        if (standard != null) h.put("standardPrice", standard);
        return engine.create("mm", MmDocTypes.MATPLANT, h, null, buyer);
    }

    public void chain(String docType, String... permissions) {
        List<WorkflowService.StepIn> steps = new ArrayList<>();
        int i = 1;
        for (String p : permissions) steps.add(new WorkflowService.StepIn(i++, p, "Step " + p));
        workflow.createChain(new WorkflowService.ChainIn(docType, "*", "INR", 0L, null, steps, "test", true), "admin");
    }

    public Doc po(String vendor, String material, Object qty, long price) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", vendor); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material); l.put("qty", qty); l.put("uom", "KG"); l.put("unitPrice", price);
        return engine.create("mm", MmDocTypes.PO, h, List.of(l), buyer);
    }

    public Doc act(String kind, String number, String action, Principal by) { return engine.transition("mm", kind, number, action, Map.of(), by); }

    public Doc releasedPo(String vendor, String material, Object qty, long price) {
        Doc p = po(vendor, material, qty, price);
        return act(MmDocTypes.PO, p.number(), "release", buyer);
    }

    public Doc gr(String po, String sloc, Object... lineQty) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", sloc); h.put("po", po); h.put("docDate", "2026-11-19");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (int i = 0; i < lineQty.length; i++) { Map<String, Object> l = new LinkedHashMap<>(); l.put("poLine", (long) (i + 1)); l.put("qty", lineQty[i]); lines.add(l); }
        return engine.create("mm", MmDocTypes.GR, h, lines, buyer);
    }

    public Doc iv(String po, String invNo, Object qty, long price, long tax) {
        Map<String, Object> h = new LinkedHashMap<>();
        Doc p = engine.get("mm", MmDocTypes.PO, po, buyer);
        h.put("companyCode", "1000"); h.put("po", po); h.put("vendor", p.data().get("vendor")); h.put("invoiceNumber", invNo); h.put("invoiceDate", "2026-11-19"); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        long net = com.alphaxine.alphavyne.platform.common.records.Qty.value(com.alphaxine.alphavyne.platform.common.records.Qty.milli(qty), price);
        h.put("grossAmount", net + tax);
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("poLine", 1L); l.put("qty", qty); l.put("unitPrice", price);
        if (tax > 0) l.put("taxAmount", tax);
        return engine.create("mm", MmDocTypes.IV, h, List.of(l), buyer);
    }

    /** The approver decides the open approval request of a document (the maker cannot). */
    public Doc approve(String module, String kind, String number) {
        var req = workflow.latest(module + "." + kind, number).orElseThrow();
        decisions.decide(req.id(), true, "ok", approver);
        return engine.get(module, kind, number, approver);
    }

    public long balance(String account) {
        return fi.store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
