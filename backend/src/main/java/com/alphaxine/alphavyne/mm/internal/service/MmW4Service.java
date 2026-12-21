package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.EventPosting;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Wave W4 Materials rules. None of them posts or moves stock: evaluated receipt settlement and the revaluation proposal create DRAFT documents (the existing documents, with their own approvals, post them) and the
 * movement simulation only asks Finance. No account, tax rate or price is named in code.
 */
@Service
public class MmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final StockService stock;
    private final List<EventPosting> events;
    private final Supplier<DocEngine> engines;
    private final Clock clock;

    @Autowired
    public MmW4Service(RecordStores stores, ConfigApi config, StockService stock, List<EventPosting> events, @Lazy DocEngine engine, Clock clock) { this(stores, config, stock, events, () -> engine, clock); }

    public MmW4Service(RecordStores stores, ConfigApi config, StockService stock, List<EventPosting> events, Supplier<DocEngine> engines, Clock clock) {
        this.stores = stores; this.config = config; this.stock = stock; this.events = events; this.engines = engines; this.clock = clock;
    }

    private RecordStore mm() { return stores.of("mm"); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    private Doc ref(String kind, String code) { return code == null ? null : mm().find("ref." + kind, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    // ---- MM-081 evaluated receipt settlement (draft only) -----------------------------------------------------------------------------------------

    /** Posted goods receipts of ERS vendors that have no live draft or posted settlement invoice yet. */
    public List<Map<String, Object>> ersProposal(String company) {
        requireOn(MmW4.CFG_ERS, "Evaluated receipt settlement");
        java.util.Set<String> done = new java.util.HashSet<>();
        for (Doc iv : mm().list(RecordStore.Query.of(MmDocTypes.IV).company(company).limit(100_000))) if (Data.str(iv.data(), "ersSource") != null && !List.of("CANCELLED", "REJECTED").contains(iv.status())) done.add(Data.str(iv.data(), "ersSource"));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc gr : mm().list(RecordStore.Query.of(MmDocTypes.GR).company(company).status("POSTED").limit(100_000))) {
            if (done.contains(gr.number())) continue;
            Doc po = mm().find(MmDocTypes.PO, String.valueOf(Data.str(gr.data(), "po"))).orElse(null);
            if (po == null || ref(MmW4.ERS_VENDOR, Data.str(po.data(), "vendor")) == null) continue;
            long net = 0;
            Map<Long, Map<String, Object>> pl = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(po.data())) pl.put(Data.lng(l, "lineNo"), l);
            for (Map<String, Object> l : Data.lines(gr.data())) { Map<String, Object> p = pl.get(Data.lng(l, "poLine")); if (p != null) net += Qty.value(Qty.milli(l, "qty"), Data.lng(p, "unitPrice")); }
            out.add(Data.mapOf("goodsReceipt", gr.number(), "po", po.number(), "vendor", Data.str(po.data(), "vendor"), "date", gr.docDate() == null ? null : gr.docDate().toString(), "net", net));
        }
        return out;
    }

    /**
     * Makes the DRAFT vendor invoice of one goods receipt: PO prices and the received quantities, the settlement number ERS-GRN. No tax is entered (the clerk adds it or the tax engine calculates it when the draft is saved
     * again); the gross amount is the net. The invoice verification (matching, tolerances, approval, posting) is the existing document.
     */
    public String ersCreate(String goodsReceipt, Principal by) {
        requireOn(MmW4.CFG_ERS, "Evaluated receipt settlement");
        Doc gr = mm().find(MmDocTypes.GR, goodsReceipt).orElseThrow(() -> new PlatformException.NotFound("Goods receipt " + goodsReceipt + " does not exist."));
        if (!"POSTED".equals(gr.status())) throw new PlatformException.Invalid("Goods receipt " + goodsReceipt + " is " + gr.status() + "; settle only a posted receipt.");
        Doc po = mm().find(MmDocTypes.PO, String.valueOf(Data.str(gr.data(), "po"))).orElseThrow();
        String vendor = Data.str(po.data(), "vendor");
        if (ref(MmW4.ERS_VENDOR, vendor) == null) throw new PlatformException.Invalid("Vendor " + vendor + " has not agreed to evaluated receipt settlement (Reference data).");
        for (Doc iv : mm().list(RecordStore.Query.of(MmDocTypes.IV).company(gr.companyCode()).limit(100_000)))
            if (goodsReceipt.equals(Data.str(iv.data(), "ersSource")) && !List.of("CANCELLED", "REJECTED").contains(iv.status())) throw new PlatformException.Conflict("Goods receipt " + goodsReceipt + " is already settled by invoice " + iv.number() + ".");
        Map<Long, Map<String, Object>> pl = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(po.data())) pl.put(Data.lng(l, "lineNo"), l);
        List<Map<String, Object>> lines = new ArrayList<>();
        long net = 0;
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> p = pl.get(Data.lng(l, "poLine"));
            if (p == null) continue;
            long q = Qty.milli(l, "qty");
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("poLine", Data.lng(l, "poLine")); x.put("qty", Qty.of(q)); x.put("unitPrice", Data.lng(p, "unitPrice"));
            lines.add(x); net += Qty.value(q, Data.lng(p, "unitPrice"));
        }
        if (lines.isEmpty() || net <= 0) throw new PlatformException.Invalid("Goods receipt " + goodsReceipt + " has nothing to settle.");
        Map<String, Object> h = new LinkedHashMap<>();
        LocalDate today = LocalDate.now(clock);
        h.put("companyCode", gr.companyCode()); h.put("po", po.number()); h.put("vendor", vendor); h.put("invoiceNumber", "ERS-" + goodsReceipt); h.put("invoiceDate", today.toString()); h.put("docDate", today.toString());
        h.put("currency", po.currency()); h.put("grossAmount", net); h.put("ersSource", goodsReceipt);
        return engines.get().create("mm", MmDocTypes.IV, h, lines, by).number();
    }

    // ---- MM-069 revaluation proposal (draft only) ----------------------------------------------------------------------------------------------

    /** Materials whose reference price differs from the current unit value of the stock by the threshold; with {@code create} also a DRAFT revaluation document (mode PRICE). */
    public Map<String, Object> revalProposal(String company, String plant, String currency, boolean create, Principal by) {
        requireOn(MmW4.CFG_REVAL_PROPOSAL, "The revaluation proposal");
        long threshold = Math.max(0, config.number(MmW4.CFG_REVAL_THRESHOLD_BP, company));
        List<Map<String, Object>> rows = new ArrayList<>(), docLines = new ArrayList<>();
        for (Doc b : mm().list(RecordStore.Query.of("ref." + MmW4.REVAL_BASIS).status("ACTIVE").limit(100_000))) {
            String m = b.number();
            var vals = stock.valuations(m, plant);
            if (vals.isEmpty() || vals.get(0).qtyMilli() <= 0 || "FIFO".equals(vals.get(0).control())) continue;
            var v = vals.get(0);
            long cur = Math.round(v.value() * 1000.0 / v.qtyMilli()), ref = Data.lng(b.data(), "referencePrice"), diff = ref - cur;
            boolean downOnly = "LOWER_OF".equals(Data.str(b.data(), "mode"));
            if (diff == 0 || (downOnly && diff > 0)) continue;
            if (cur > 0 && Math.abs(diff) * 10_000.0 / cur < threshold) continue;
            rows.add(Data.mapOf("material", m, "qtyMilli", v.qtyMilli(), "currentUnitValue", cur, "referencePrice", ref, "change", Qty.value(v.qtyMilli(), ref) - v.value()));
            docLines.add(Data.mapOf("material", m, "newUnitPrice", ref));
        }
        String doc = null;
        if (create && !docLines.isEmpty()) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", company); h.put("mode", "PRICE"); h.put("plant", plant); h.put("docDate", LocalDate.now(clock).toString()); h.put("currency", currency);
            doc = engines.get().create("mm", MmW3.REVALUATION, h, docLines, by).number();
        }
        return Data.mapOf("company", company, "plant", plant, "rows", rows, "draft", doc);
    }

    // ---- MM-070 movement simulation ---------------------------------------------------------------------------------------------------------------

    /** Whether Finance can post the event of a movement type for a material: the problems Finance reports (empty = it can). Nothing is posted and nothing moves. */
    public Map<String, Object> simulateMovement(String company, String movementType, String plant, String material, long amount, LocalDate date, String currency) {
        requireOn(MmW4.CFG_SIMULATE, "Movement simulation");
        Doc t = ref(MmW3.MOVEMENT_TYPE, movementType);
        if (t == null) throw new PlatformException.Invalid("Movement type " + movementType + " is not an active movement type.");
        String event = Data.str(t.data(), "businessEvent");
        if (event == null || event.isBlank()) return Data.mapOf("movementType", movementType, "event", null, "posts", false, "problems", List.of(), "note", "This movement type posts nothing to Finance.");
        var v = stock.valuations(material, plant);
        if (v.isEmpty()) throw new PlatformException.Invalid("Material " + material + " has no valuation setup for plant " + plant + ".");
        if (events.isEmpty()) throw new PlatformException.Conflict("Finance posting events are not available.");
        Map<String, String> dims = new LinkedHashMap<>();
        dims.put("materialGroup", v.get(0).valuationClass()); dims.put("plant", plant);
        PostingRequest r = new PostingRequest(event, company, date == null ? LocalDate.now(clock) : date, currency, "mm", "MM_SIMULATION", "SIM", null, "Simulation", "SIM", dims,
                List.of(new PostingRequest.Item("VALUE", Math.max(1, amount), Map.of("materialGroup", v.get(0).valuationClass()), material)), List.of(), "system");
        List<String> problems = events.get(0).problems(r);
        return Data.mapOf("movementType", movementType, "event", event, "valuationClass", v.get(0).valuationClass(), "posts", true, "problems", problems, "postable", problems.isEmpty());
    }
}
