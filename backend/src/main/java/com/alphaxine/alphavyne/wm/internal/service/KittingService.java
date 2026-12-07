package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Production kitting (WM-006): staging the components of a production order in the issue bin of its warehouse before the order issues them. A kit is an ordinary discrete
 * pick wave whose lines carry the production order as their reference, so releasing it plans and creates the pick tasks (whole kit or none, bin strategy and route as for any
 * wave) and the tasks are confirmed on the floor like any other. The production order then issues the staged stock through the normal goods issue. What was already kitted
 * is worked out from the pick tasks that name the order, never stored, so a second kit only covers what is still missing.
 */
@Service
public class KittingService {
    /** Document kind of a production order, addressed through the generic engine so WM does not depend on the PP module. */
    private static final String PRODORDER = "PRODORDER";
    private final DocEngine engine;
    private final WarehouseService wm;

    public KittingService(DocEngine engine, WarehouseService wm) { this.engine = engine; this.wm = wm; }

    private static boolean forOrder(Doc task, String order) {
        String ref = Data.str(task.data(), "reference");
        return ref != null && (ref.equals(order) || ref.endsWith(":" + order));
    }

    /** Per component of the order: planned, issued, kitted (pick tasks not cancelled), picked (confirmed), still to kit. */
    public Map<String, Object> status(String order, Principal by) {
        Doc prd = engine.get("pp", PRODORDER, order, by);
        String plant = Data.str(prd.data(), "plant"), sloc = Data.str(prd.data(), "storageLocation");
        List<Doc> tasks = engine.list("wm", WmDocTypes.TASK, RecordStore.Query.of(WmDocTypes.TASK).limit(100_000), by).stream().filter(t -> "PICK".equals(Data.str(t.data(), "taskType")) && !"CANCELLED".equals(t.status()) && forOrder(t, order)).toList();
        List<Object> rows = new ArrayList<>();
        boolean complete = true;
        for (Map<String, Object> l : Data.lines(prd.data())) {
            String material = Data.str(l, "component");
            long planned = Data.lng(l, "qtyMilli"), issued = Data.lng(l, "issuedMilli"), kitted = 0, picked = 0;
            for (Doc t : tasks) if (material.equals(Data.str(t.data(), "material"))) { long q = Qty.milli(t.data(), "qty"); kitted += q; if ("CONFIRMED".equals(t.status())) picked += q; }
            long toKit = Math.max(0, planned - Math.max(kitted, issued));
            if (toKit > 0 || picked < kitted) complete = false;
            rows.add(Data.mapOf("component", material, "uom", Data.str(l, "uom"), "plannedMilli", planned, "issuedMilli", issued, "kittedMilli", kitted, "pickedMilli", picked, "toKitMilli", toKit,
                    "state", issued >= planned ? "ISSUED" : toKit > 0 ? (kitted > 0 ? "PARTIALLY_KITTED" : "NOT_KITTED") : picked >= kitted ? "STAGED" : "PICKING"));
        }
        return Data.mapOf("order", order, "status", prd.status(), "plant", plant, "storageLocation", sloc, "managed", wm.isManaged(plant, sloc), "lines", rows, "kitComplete", complete && !rows.isEmpty());
    }

    /** A draft pick wave for what is still missing of the order's components. Refused if nothing is missing, the order is not released, or its location is not bin-managed. */
    @Transactional
    @SuppressWarnings("unchecked")
    public Doc createKit(String order, Principal by) {
        Doc prd = engine.get("pp", PRODORDER, order, by);
        if (!"RELEASED".equals(prd.status()) && !"IN_PROGRESS".equals(prd.status())) throw new PlatformException.Conflict("Production order " + order + " is " + prd.status() + "; only a released order can be kitted.");
        String plant = Data.str(prd.data(), "plant"), sloc = Data.str(prd.data(), "storageLocation");
        if (!wm.isManaged(plant, sloc)) throw new PlatformException.Invalid("Storage location " + plant + "/" + sloc + " has no storage bins; kitting needs a bin-managed warehouse. Issue the components directly.");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Object o : (List<Object>) status(order, by).get("lines")) {
            Map<String, Object> r = (Map<String, Object>) o;
            long open = Data.lng(r, "toKitMilli");
            if (open > 0) lines.add(Data.mapOf("reference", order, "material", Data.str(r, "component"), "qty", Qty.of(open)));
        }
        if (lines.isEmpty()) throw new PlatformException.Conflict("Nothing is left to kit for production order " + order + ".");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("plant", plant); h.put("storageLocation", sloc); h.put("mode", "DISCRETE"); h.put("note", "Kit for production order " + order);
        Doc wave = engine.create("wm", WmDocTypes.WAVE, h, lines, by);
        engine.follow(prd, "WM_WAVE", wave.number(), null, by.username());
        return wave;
    }
}
