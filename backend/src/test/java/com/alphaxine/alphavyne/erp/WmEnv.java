package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.config.WmModuleConfig;
import com.alphaxine.alphavyne.wm.internal.service.CrossDockService;
import com.alphaxine.alphavyne.wm.internal.service.InventoryInsightService;
import com.alphaxine.alphavyne.wm.internal.service.ScanCore;
import com.alphaxine.alphavyne.wm.internal.service.ScanService;
import com.alphaxine.alphavyne.wm.internal.service.SlottingService;
import com.alphaxine.alphavyne.wm.internal.service.StubForecast;
import com.alphaxine.alphavyne.wm.internal.service.StubRfidReader;
import com.alphaxine.alphavyne.wm.internal.service.WaveService;
import com.alphaxine.alphavyne.wm.internal.service.WmHooks;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Warehouse environment for the wave 3 WM rows: ErpEnv plus scan, wave, cross-dock, slotting and insight services on an advanceable clock, with one managed warehouse 1010/0002 (bins R1 receiving, I1 issue, A1-A3 storage). */
public class WmEnv extends ErpEnv {
    public ScanCore core;
    public WaveService waves;
    public CrossDockService xdock;
    public SlottingService slotting;
    public InventoryInsightService insight;
    public ScanService scans;
    public final MutableClock clock;
    /** Sales lookups the cross-dock service verifies outbound references against and reads open deliveries from; empty until a test adds one. */
    public List<com.alphaxine.alphavyne.wm.api.OutboundDemandLookup> outboundLookups;   // assigned in extendHooks (it runs inside the super constructor)
    public final com.alphaxine.alphavyne.wm.internal.service.ReplenishmentRequisitionService requisitions;
    public String m1, m2;

    protected WmEnv(Parts p, MutableClock clock) {
        super(p);
        this.clock = clock;
        scans = new ScanService(core, warehouse, engine, p.audit(), p.clock(), List.of(new StubRfidReader()));
        requisitions = new com.alphaxine.alphavyne.wm.internal.service.ReplenishmentRequisitionService(insight, engine, p.org(), p.md(), p.clock());
        for (var k : new WmModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (Object[] t : new Object[][] {{"REC", "RECEIVING", null, null}, {"STO", "STORAGE", "NEXT_EMPTY_BIN", "PICK_PATH"}, {"ISS", "ISSUING", null, null}}) {
            Map<String, Object> f = new java.util.LinkedHashMap<>();
            f.put("name", "Type " + t[0]); f.put("role", t[1]);
            if (t[2] != null) { f.put("putawayStrategy", t[2]); f.put("pickStrategy", t[3]); }
            refs.create("wm", WmDocTypes.STORAGE_TYPE, new ReferenceService.Change((String) t[0], true, f), user);
        }
        bin("R1", "REC", null, null, null); bin("I1", "ISS", null, null, null);
        bin("A1", "STO", null, 10, null); bin("A2", "STO", null, 20, null); bin("A3", "STO", null, 30, null);
        m1 = material("Scan item one", "EA"); m2 = material("Scan item two", "EA");
        barcode("4006381333931", m1, null); barcode("9501101530003", m2, 6);
    }

    public static WmEnv create() {
        com.alphaxine.alphavyne.fi.FiEnv fi = new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026);
        MutableClock clock = new MutableClock(Instant.parse("2026-11-20T09:00:00Z"));
        Parts base = inMemoryParts(fi);
        return new WmEnv(new Parts(clock, base.audit(), base.records(), base.numbering(), base.links(), base.md(), base.org(), base.posting(), base.subledger(), base.config()), clock);
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        core = new ScanCore(p.records(), p.md(), warehouse, p.config(), p.audit(), p.clock());
        waves = new WaveService(warehouse, p.audit());
        outboundLookups = new java.util.ArrayList<>();
        xdock = new CrossDockService(warehouse, p.audit(), p.config(), p.clock(), outboundLookups);
        slotting = new SlottingService(warehouse, p.config(), p.clock());
        insight = new InventoryInsightService(warehouse, p.config(), p.audit(), p.clock(), List.of(new StubForecast()));
        hooks.add(new WmHooks.SessionHook(core)); hooks.add(new WmHooks.WaveHook(waves)); hooks.add(new WmHooks.XDockHook(xdock));
    }

    public Doc bin(String code, String type, Integer capacity, Integer sequence, String fixed) {
        Map<String, Object> f = new java.util.LinkedHashMap<>();
        f.put("plant", "1010"); f.put("storageLocation", "0002"); f.put("binCode", code); f.put("storageType", type);
        if (capacity != null) f.put("capacity", capacity);
        if (sequence != null) f.put("sequence", sequence);
        if (fixed != null) f.put("fixedMaterial", fixed);
        return engine.create("wm", WmDocTypes.BIN, f, null, user);
    }

    public void barcode(String code, String material, Integer unitQty) {
        Map<String, Object> f = new java.util.LinkedHashMap<>();
        f.put("material", material);
        if (unitQty != null) f.put("unitQty", unitQty);
        refs.create("wm", WmDocTypes.BARCODE_MAP, new ReferenceService.Change(code, true, f), user);
    }

    public Doc session(String process, String reference, boolean blind) {
        Map<String, Object> h = ErpEnv.m("process", process, "plant", "1010", "storageLocation", "0002");
        if (reference != null) h.put("reference", reference);
        if (blind) h.put("blind", true);
        return create("wm", WmDocTypes.SCANSESSION, h, null);
    }

    public static ScanService.Event ev(String ref, String code, String bin, String qty) { return new ScanService.Event(ref, code, bin, qty, "SCANNER", null, null); }

    public List<Map<String, Object>> scan(Doc session, ScanService.Event... events) { return scans.submit(session.number(), List.of(events), user); }

    public List<Doc> tasks(String type, String status) {
        return engine.list("wm", WmDocTypes.TASK, RecordStore.Query.of(WmDocTypes.TASK).status(status), user).stream().filter(t -> type == null || type.equals(Data.str(t.data(), "taskType"))).sorted(java.util.Comparator.comparing(Doc::number)).toList();
    }

    /** Stock of a material in a bin, in whole units. */
    public long inBin(String material, String bin) {
        return warehouse.binStock("1010", "0002", material).stream().filter(r -> r.bin().equals(bin)).mapToLong(r -> r.qtyMilli() / 1000).sum();
    }

    /** Goods receipt of qty into the receiving bin and every putaway task confirmed to the suggested bin (or the given one). */
    public void stock(String material, long qty, String ref, String toBin) {
        warehouse.receive("1010", "0002", material, qty * 1000, ref, "test");
        for (Doc t : tasks("PUTAWAY", "OPEN")) if (ref.equals(Data.str(t.data(), "reference"))) engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm", toBin == null ? Map.of() : Map.of("toBin", toBin), user);
    }
}
