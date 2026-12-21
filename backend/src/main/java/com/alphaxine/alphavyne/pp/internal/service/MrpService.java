package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpConfigKeys;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Material requirements planning for one plant. Gross requirements are the open sales orders; they are exploded through the released bills of material level by level
 * (parents before components). Per material: net = gross + safety stock - stock - open supply (production orders not yet received, purchase orders not yet received).
 * A product with a released BOM becomes a planned order, anything else a purchase proposal; both are rounded up to the lot-size multiple. Planned orders and
 * purchase proposals are dated by lead time: the need date is the earliest demand date (components: the start date of the parent order), the start or order date is that many working days earlier on the plant calendar. Released master production schedules are independent demand; a planning horizon leaves later demand for later runs.
 */
@Service
public class MrpService {
    private final DocEngine engine;
    private final RecordStores stores;
    private final PlmApi plm;
    private final StockApi stock;
    private final SalesApi sales;
    private final OrgDirectory org;
    private final NumberingApi numbering;
    private final Clock clock;
    private final ConfigApi config;
    private final CalendarService calendars;
    private final MrpPlantData plantData;

    public MrpService(DocEngine engine, RecordStores stores, PlmApi plm, StockApi stock, SalesApi sales, OrgDirectory org, NumberingApi numbering, Clock clock, ConfigApi config) {
        this.engine = engine; this.stores = stores; this.plm = plm; this.stock = stock; this.sales = sales; this.org = org; this.numbering = numbering; this.clock = clock; this.config = config;
        this.calendars = new CalendarService(stores, config);
        this.plantData = new MrpPlantData(stores, config);
    }

    /** One plant of a multi-plant run. */
    public record PlantRun(String plant, String companyCode, String storageLocation) {}

    private static LocalDate date(String s, LocalDate dflt) {
        if (s == null || s.isBlank()) return dflt;
        try { return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s); } catch (RuntimeException e) { return dflt; }
    }

    private static void earliest(Map<String, LocalDate> need, String material, LocalDate d) { need.merge(material, d, (a, b) -> a.isBefore(b) ? a : b); }

    private long leadDays(String material, String plant, boolean made) { return plantData.lead(material, plant, made, Math.max(0, param(material, "leadTimeDays") / 1000)); }

    private static BigDecimal bd(long v) { return BigDecimal.valueOf(v); }

    private String mode(String material, String plant) { return plantData.mode(material, plant, mode(material)); }

    private long safety(String material, String plant) { return plantData.safety(material, plant, param(material, "safetyStock")); }

    private String mode(String material) {
        return stores.of("pp").find("ref." + PpDocTypes.MRP_PARAM, material).filter(d -> "ACTIVE".equals(d.status())).map(d -> Data.str(d.data(), "mode")).filter(x -> x != null && !x.isBlank()).orElse("MTS");
    }

    private long param(String material, String key) {
        return stores.of("pp").find("ref." + PpDocTypes.MRP_PARAM, material).filter(d -> "ACTIVE".equals(d.status())).map(d -> d.data().get(key) == null ? 0L : Qty.milli(d.data().get(key))).orElse(0L);
    }

    /** Runs MRP as the signed-in user: earlier open planned orders of the plant are cancelled and regenerated; the result is stored as an MRP run document. */
    @Transactional
    public Doc run(String plant, String company, String storageLocation, Principal by) { return run(plant, company, storageLocation, null, by); }

    /** One run per plant, in one transaction. Each plant is planned on its own (stock and supply of other plants are not netted, no transfer proposals). */
    @Transactional
    public List<Doc> runPlants(List<PlantRun> plants, Integer horizonDays, Principal by) {
        if (plants == null || plants.isEmpty()) throw new PlatformException.Invalid("Give at least one plant.");
        java.util.Set<String> seenPlants = new java.util.HashSet<>();
        List<Doc> out = new ArrayList<>();
        for (PlantRun p : plants) {
            if (p == null || p.plant() == null || p.companyCode() == null || p.storageLocation() == null) throw new PlatformException.Invalid("Each plant needs plant, company code and storage location.");
            if (!seenPlants.add(p.plant())) throw new PlatformException.Invalid("Plant " + p.plant() + " is listed twice.");
            if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, p.companyCode())) throw new PlatformException.Forbidden("You have no access to company code " + p.companyCode() + ".");
        }
        for (PlantRun p : plants) out.add(run(p.plant(), p.companyCode(), p.storageLocation(), horizonDays, by));
        return out;
    }

    /** As {@link #run(String, String, String, Principal)} with a planning horizon in calendar days (null = the pp.mrp.horizon_days setting, 0 = no limit). */
    @Transactional
    public Doc run(String plant, String company, String storageLocation, Integer horizonDays, Principal by) { return run(plant, company, storageLocation, horizonDays, null, by); }

    /**
     * As above for the products of one MRP controller only (gap wave 4, needs pp.mrp.plant_data_enabled: the controller is a field of the plant-level MRP data). Products of other controllers are
     * still netted and exploded as components but get no proposal of their own; products of MRP type ND get none either.
     */
    @Transactional
    public Doc run(String plant, String company, String storageLocation, Integer horizonDays, String controller, Principal by) {
        if (controller != null && !controller.isBlank() && !plantData.on()) throw new PlatformException.Invalid("Planning for one MRP controller needs the plant-level MRP data (configuration " + PpModuleConfig.Keys.PLANT_DATA + ").");
        final String ctl = controller == null || controller.isBlank() ? null : controller;
        LocalDate today = LocalDate.now(clock);
        long hz = horizonDays != null ? Math.max(0, horizonDays) : Math.max(0, config.number(PpConfigKeys.MRP_HORIZON_DAYS, null));
        LocalDate horizonEnd = hz > 0 ? today.plusDays(hz) : null;
        PlantCalendar cal = calendars.of(plant);
        Map<String, LocalDate> need = new HashMap<>();
        int beyond = 0, mpsLines = 0, skippedCount = 0;
        List<String> notes = new ArrayList<>();
        for (Doc old : engine.list("pp", PpDocTypes.PLANORDER, RecordStore.Query.of(PpDocTypes.PLANORDER).status("OPEN").limit(5000), by))
            if (plant.equals(Data.str(old.data(), "plant")) && Data.str(old.data(), "run") != null) engine.transition("pp", PpDocTypes.PLANORDER, old.number(), "cancel", Map.of(), by);
        Map<String, Long> gross = new LinkedHashMap<>();
        Map<String, String> uom = new HashMap<>();
        Map<String, List<SalesApi.Demand>> pegged = new LinkedHashMap<>();
        Map<String, Long> peggedSupply = peggedSupply(plant);
        for (SalesApi.Demand d : sales.openDemand(plant, by)) {
            LocalDate when = date(d.requestedDate(), today);
            if (horizonEnd != null && when.isAfter(horizonEnd)) { beyond++; continue; }
            earliest(need, d.material(), when);
            if (d.uom() != null) uom.putIfAbsent(d.material(), d.uom());
            if (!"MTS".equals(mode(d.material(), plant))) {
                // made to order: planned against the sales-order line itself, never netted against stock or other demand
                long have = peggedSupply.getOrDefault(d.order() + "|" + d.material(), 0L), covered = Math.min(have, d.openQtyMilli());
                peggedSupply.merge(d.order() + "|" + d.material(), -covered, Long::sum);
                if (d.openQtyMilli() - covered > 0) pegged.computeIfAbsent(d.material(), k -> new ArrayList<>()).add(new SalesApi.Demand(d.order(), d.material(), d.openQtyMilli() - covered, d.uom(), d.requestedDate()));
                gross.putIfAbsent(d.material(), 0L);
            } else gross.merge(d.material(), d.openQtyMilli(), Long::sum);
        }
        // released master production schedules are independent demand for the products they list
        for (Doc m : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.MPS).status("RELEASED").limit(5000))) {
            if (!plant.equals(Data.str(m.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(m.data())) {
                LocalDate when = date(Data.str(l, "date"), today);
                if (horizonEnd != null && when.isAfter(horizonEnd)) { beyond++; continue; }
                long q = Qty.milli(l.get("qty"));
                if (q <= 0) continue;
                String mat = Data.str(l, "material");
                gross.merge(mat, q, Long::sum); earliest(need, mat, when); mpsLines++;
            }
        }
        if (beyond > 0) notes.add(beyond + " demand line(s) are needed after the planning horizon (" + horizonEnd + ") and were left for a later run.");
        if (mpsLines > 0) notes.add(mpsLines + " line(s) of released master production schedules were planned as independent demand.");
        if (gross.isEmpty()) notes.add("There is no open sales-order demand in plant " + plant + "; only safety stock can trigger proposals for the products you list in MRP parameters.");
        // every material that has a safety stock also takes part, even without demand
        for (Doc p : stores.of("pp").list(RecordStore.Query.of("ref." + PpDocTypes.MRP_PARAM).limit(5000))) gross.putIfAbsent(p.number(), 0L);
        for (String pm : plantData.materialsWithSafety(plant)) gross.putIfAbsent(pm, 0L);
        // reachable materials and their BOMs
        Map<String, PlmApi.BomView> boms = new HashMap<>();
        Map<String, Integer> indegree = new LinkedHashMap<>();
        Deque<String> todo = new ArrayDeque<>(gross.keySet());
        Set<String> seen = new LinkedHashSet<>(gross.keySet());
        for (String m : gross.keySet()) indegree.putIfAbsent(m, 0);
        while (!todo.isEmpty()) {
            String m = todo.poll();
            Optional<PlmApi.BomView> b = plm.releasedBom(m, plant, today);
            if (b.isEmpty()) continue;
            boms.put(m, b.get());
            for (PlmApi.Component c : b.get().components()) {
                uom.putIfAbsent(c.material(), c.uom());
                indegree.merge(c.material(), 1, Integer::sum);
                if (seen.add(c.material())) todo.add(c.material());
            }
        }
        Map<String, Long> supply = openSupply(plant, by, notes);
        Map<String, Long> netBefore = new HashMap<>();
        List<Object> planned = new ArrayList<>(), purchases = new ArrayList<>();
        Deque<String> ready = new ArrayDeque<>(); indegree.forEach((k, v) -> { if (v == 0) ready.add(k); });
        int guard = 0;
        while (!ready.isEmpty() && guard++ < 100_000) {
            String m = ready.poll();
            for (SalesApi.Demand pd : pegged.getOrDefault(m, List.of())) {
                PlmApi.BomView pb = boms.get(m);
                String md = mode(m, plant);
                LocalDate pdue = date(pd.requestedDate(), today), pstart = cal.minusWorkdays(pdue, leadDays(m, plant, boms.containsKey(m)));
                Map<String, Object> row = Data.mapOf("material", m, "grossMilli", pd.openQtyMilli(), "proposalMilli", pd.openQtyMilli(), "mode", md, "salesOrder", pd.order());
                if (pb != null || "ETO".equals(md)) {
                    Map<String, Object> h = new LinkedHashMap<>();
                    h.put("material", m); h.put("plant", plant); h.put("companyCode", company); h.put("storageLocation", storageLocation); h.put("qty", Qty.of(pd.openQtyMilli()));
                    h.put("dueDate", pdue.toString()); h.put("startDate", pstart.toString()); h.put("run", "pending");
                    h.put("mode", md); h.put("salesOrder", pd.order());
                    row.put("dueDate", pdue.toString()); row.put("startDate", pstart.toString()); row.put("leadDays", leadDays(m, plant, boms.containsKey(m))); row.put("lateStart", pstart.isBefore(today));
                    Doc po = engine.create("pp", PpDocTypes.PLANORDER, h, List.of(), by);
                    row.put("plannedOrder", po.number()); planned.add(row);
                    if (pb != null) for (PlmApi.Component c : pb.components()) {
                        long dep = bd(c.qtyMilli()).multiply(bd(pd.openQtyMilli())).divide(bd(pb.baseQtyMilli()), 12, RoundingMode.HALF_UP).multiply(BigDecimal.ONE.add(bd(c.scrapBp()).divide(bd(10000), 12, RoundingMode.HALF_UP))).setScale(0, RoundingMode.HALF_UP).longValue();
                        gross.merge(c.material(), dep, Long::sum); earliest(need, c.material(), pstart);
                    }
                } else { row.put("uom", uom.getOrDefault(m, "EA")); row.put("needDate", pdue.toString()); row.put("orderDate", cal.minusWorkdays(pdue, leadDays(m, plant, boms.containsKey(m))).toString()); purchases.add(row); }
            }
            long g = gross.getOrDefault(m, 0L), safety = safety(m, plant), have = stock.available(m, plant), open = supply.getOrDefault(m, 0L);
            long net = g + safety - have - open;
            netBefore.put(m, g + safety - have);
            long proposal = 0;
            boolean skipped = net > 0 && (plantData.excluded(m, plant) || (ctl != null && !ctl.equals(plantData.controller(m, plant))));
            if (skipped) skippedCount++;
            if (net > 0 && !skipped) {
                long lot = param(m, "lotSize");
                proposal = plantData.size(m, plant, net, lot);
                PlmApi.BomView b = boms.get(m);
                Map<String, Object> row = Data.mapOf("material", m, "grossMilli", g, "safetyMilli", safety, "stockMilli", have, "openSupplyMilli", open, "netMilli", net, "proposalMilli", proposal);
                LocalDate due = need.getOrDefault(m, today), start = cal.minusWorkdays(due, leadDays(m, plant, boms.containsKey(m)));
                row.put("dueDate", due.toString()); row.put("leadDays", leadDays(m, plant, boms.containsKey(m)));
                if (b != null) {
                    row.put("startDate", start.toString()); row.put("lateStart", start.isBefore(today));
                    Map<String, Object> h = new LinkedHashMap<>();
                    h.put("material", m); h.put("plant", plant); h.put("companyCode", company); h.put("storageLocation", storageLocation); h.put("qty", Qty.of(proposal)); h.put("dueDate", due.toString()); h.put("startDate", start.toString()); h.put("run", "pending");
                    List<Long> parts = plantData.chunks(m, plant, proposal);
                    h.put("qty", Qty.of(parts.get(0)));
                    Doc po = engine.create("pp", PpDocTypes.PLANORDER, h, List.of(), by);
                    row.put("plannedOrder", po.number()); planned.add(row);
                    if (parts.size() > 1) {
                        List<Object> extra = new ArrayList<>();
                        for (int pi = 1; pi < parts.size(); pi++) { Map<String, Object> h2 = new LinkedHashMap<>(h); h2.put("qty", Qty.of(parts.get(pi))); extra.add(engine.create("pp", PpDocTypes.PLANORDER, h2, List.of(), by).number()); }
                        row.put("extraPlannedOrders", extra);
                    }
                    for (PlmApi.Component c : b.components()) {
                        long dep = bd(c.qtyMilli()).multiply(bd(proposal)).divide(bd(b.baseQtyMilli()), 12, RoundingMode.HALF_UP).multiply(BigDecimal.ONE.add(bd(c.scrapBp()).divide(bd(10000), 12, RoundingMode.HALF_UP))).setScale(0, RoundingMode.HALF_UP).longValue();
                        gross.merge(c.material(), dep, Long::sum); earliest(need, c.material(), start);
                    }
                } else { row.put("uom", uom.getOrDefault(m, "EA")); row.put("needDate", due.toString()); row.put("orderDate", start.toString()); row.put("lateStart", start.isBefore(today)); purchases.add(row); }
            }
            PlmApi.BomView b = boms.get(m);
            if (b != null) for (PlmApi.Component c : b.components()) if (indegree.merge(c.material(), -1, Integer::sum) == 0) ready.add(c.material());
        }
        if (guard >= 100_000) throw new PlatformException.Invalid("The structure does not resolve; check the bills of material for a cycle.");
        if (skippedCount > 0) notes.add(skippedCount + " product(s) with a net requirement got no proposal: MRP type ND or another MRP controller.");
        List<Map<String, Object>> exceptions = null;
        if (config.bool(PpModuleConfig.Keys.MRP_EXCEPTIONS, company)) {
            exceptions = MrpExceptions.analyze(supplyDocs(plant, by), m -> netBefore.containsKey(m) ? netBefore.get(m) : gross.getOrDefault(m, 0L) + safety(m, plant) - stock.available(m, plant), need, config.number(PpModuleConfig.Keys.EXCEPTION_TOLERANCE_DAYS, company), today);
            if (!exceptions.isEmpty()) notes.add(exceptions.size() + " exception message(s) for existing supply; nothing was changed (see the exceptions table).");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        if (exceptions != null) data.put("exceptions", new ArrayList<Object>(exceptions));
        data.put("plant", plant); data.put("companyCode", company); data.put("storageLocation", storageLocation); data.put("planned", planned); data.put("purchases", purchases); data.put("notes", notes); data.put("horizonDays", hz); if (horizonEnd != null) data.put("horizonEnd", horizonEnd.toString()); data.put("mpsLines", mpsLines);
        Instant at = Instant.now(clock);
        Doc run = stores.of("pp").insert(new Doc(0, PpDocTypes.MRPRUN, numbering.next("PP_" + PpDocTypes.MRPRUN, "*", 0), company, "COMPLETED", null, today, null, 0, data, by.username(), at, by.username(), at, 0));
        // tie the planned orders to the run
        for (Object o : planned) {
            @SuppressWarnings("unchecked") String n = (String) ((Map<String, Object>) o).get("plannedOrder");
            Doc po = stores.of("pp").find(PpDocTypes.PLANORDER, n).orElseThrow();
            stores.of("pp").update(po.put("run", run.number()));
            if (((Map<String, Object>) o).get("extraPlannedOrders") instanceof List<?> ex) for (Object x : ex) {
                Doc po2 = stores.of("pp").find(PpDocTypes.PLANORDER, String.valueOf(x)).orElseThrow();
                stores.of("pp").update(po2.put("run", run.number()));
            }
        }
        return run;
    }

    private static boolean isPegged(Doc o) { String md = Data.str(o.data(), "mode"); return md != null && !"MTS".equals(md) && Data.str(o.data(), "salesOrder") != null; }

    /** Open quantity of production orders and planned orders made for a sales order (key: order|material). */
    private Map<String, Long> peggedSupply(String plant) {
        Map<String, Long> out = new HashMap<>();
        for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS"})
            for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).status(st).limit(5000)))
                if (plant.equals(Data.str(o.data(), "plant")) && isPegged(o)) out.merge(Data.str(o.data(), "salesOrder") + "|" + Data.str(o.data(), "material"), Math.max(0, Data.lng(o.data(), "qtyMilli") - Data.lng(o.data(), "scrapMilli") - Data.lng(o.data(), "reworkMilli") - Data.lng(o.data(), "receivedMilli")), Long::sum);
        for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status("FIRMED").limit(5000)))
            if (plant.equals(Data.str(pl.data(), "plant")) && isPegged(pl)) out.merge(Data.str(pl.data(), "salesOrder") + "|" + Data.str(pl.data(), "material"), Qty.milli(pl.data().get("qty")), Long::sum);
        return out;
    }

    /** Existing supply as the exception analysis sees it: production orders, firmed planned orders and purchase orders with an open quantity and a date. */
    private List<MrpExceptions.SupplyDoc> supplyDocs(String plant, Principal by) {
        List<MrpExceptions.SupplyDoc> out = new ArrayList<>();
        for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS"})
            for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).status(st).limit(5000))) {
                if (!plant.equals(Data.str(o.data(), "plant")) || isPegged(o)) continue;
                long open = Math.max(0, Data.lng(o.data(), "qtyMilli") - Data.lng(o.data(), "scrapMilli") - Data.lng(o.data(), "reworkMilli") - Data.lng(o.data(), "receivedMilli"));
                String d = Data.str(o.data(), "scheduledFinish") != null ? Data.str(o.data(), "scheduledFinish") : Data.str(o.data(), "dueDate") != null ? Data.str(o.data(), "dueDate") : o.docDate() == null ? null : o.docDate().toString();
                boolean started = "IN_PROGRESS".equals(o.status()) || Data.lng(o.data(), "issuedValue") != 0 || Data.lng(o.data(), "activityValue") != 0 || Data.lng(o.data(), "receivedMilli") != 0;
                out.add(new MrpExceptions.SupplyDoc("Production order", o.number(), Data.str(o.data(), "material"), open, date(d, null), started));
            }
        for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status("FIRMED").limit(5000)))
            if (plant.equals(Data.str(pl.data(), "plant")) && !isPegged(pl)) out.add(new MrpExceptions.SupplyDoc("Firmed planned order", pl.number(), Data.str(pl.data(), "material"), Qty.milli(pl.data().get("qty")), date(Data.str(pl.data(), "dueDate"), null), false));
        try {
            for (String st : new String[] {"RELEASED", "PARTIALLY_RECEIVED"})
                for (Doc po : engine.list("mm", "PO", RecordStore.Query.of("PO").status(st).limit(5000), by)) {
                    if (!plant.equals(Data.str(po.data(), "plant"))) continue;
                    for (Map<String, Object> l : Data.lines(po.data()))
                        out.add(new MrpExceptions.SupplyDoc("Purchase order", po.number(), Data.str(l, "material"), Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli")), date(Data.str(l, "deliveryDate"), null), Data.lng(l, "receivedMilli") != 0));
                }
        } catch (PlatformException e) { /* the purchase orders are not readable by this user: the run's notes already say so */ }
        return out;
    }

    private Map<String, Long> openSupply(String plant, Principal by, List<String> notes) {
        Map<String, Long> out = new HashMap<>();
        for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS"})
            for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).status(st).limit(5000)))
                if (plant.equals(Data.str(o.data(), "plant")) && !isPegged(o)) out.merge(Data.str(o.data(), "material"), Math.max(0, Data.lng(o.data(), "qtyMilli") - Data.lng(o.data(), "scrapMilli") - Data.lng(o.data(), "reworkMilli") - Data.lng(o.data(), "receivedMilli")), Long::sum);
        // open planned orders that no run owns (a replacement for scrapped quantity, entered by hand) count as supply too
        for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status("OPEN").limit(5000)))
            if (plant.equals(Data.str(pl.data(), "plant")) && Data.str(pl.data(), "run") == null && !isPegged(pl)) out.merge(Data.str(pl.data(), "material"), Qty.milli(pl.data().get("qty")), Long::sum);
        // firmed planned orders are kept by every run and count as supply (wave 9b)
        for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status("FIRMED").limit(5000)))
            if (plant.equals(Data.str(pl.data(), "plant")) && !isPegged(pl)) out.merge(Data.str(pl.data(), "material"), Qty.milli(pl.data().get("qty")), Long::sum);
        try {
            for (String st : new String[] {"RELEASED", "PARTIALLY_RECEIVED"})
                for (Doc po : engine.list("mm", "PO", RecordStore.Query.of("PO").status(st).limit(5000), by)) {
                    if (!plant.equals(Data.str(po.data(), "plant"))) continue;
                    for (Map<String, Object> l : Data.lines(po.data())) out.merge(Data.str(l, "material"), Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli")), Long::sum);
                }
        } catch (PlatformException e) {
            notes.add("Open purchase orders were not counted as supply: " + e.getMessage());
        }
        return out;
    }

    /** One draft purchase requisition for all purchase proposals of the run. */
    @Transactional
    public Doc requisition(String runNumber, Principal by) {
        Doc run = engine.get("pp", PpDocTypes.MRPRUN, runNumber, by);
        if (Data.str(run.data(), "requisition") != null) throw new PlatformException.Conflict("Run " + run.number() + " already produced requisition " + Data.str(run.data(), "requisition") + ".");
        List<Map<String, Object>> lines = new ArrayList<>();
        if (run.data().get("purchases") instanceof List<?> ps) for (Object o : ps) {
            @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
            lines.add(Data.mapOf("material", r.get("material"), "qty", Qty.of(Data.lng(r, "proposalMilli")), "uom", r.get("uom") == null ? "EA" : r.get("uom"), "requiredDate", r.get("needDate") == null ? LocalDate.now(clock).toString() : r.get("needDate")));
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Run " + run.number() + " has no purchase proposals.");
        String company = Data.str(run.data(), "companyCode");
        Map<String, Object> h = Data.mapOf("companyCode", company, "plant", Data.str(run.data(), "plant"), "docDate", LocalDate.now(clock).toString(), "currency", org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company " + company + " has no currency.")), "requester", by.username(), "note", "From MRP run " + run.number());
        Doc pr = engine.create("mm", "PR", h, lines, by);
        engine.follow(run, "PR", pr.number(), company, by.username());
        Doc fresh = stores.of("pp").find(PpDocTypes.MRPRUN, run.number()).orElseThrow();
        stores.of("pp").update(fresh.put("requisition", pr.number()));
        return pr;
    }

    /** Creates the production order for a planned order (components from the BOM, operations from the routing) and marks the planned order converted. */
    @Transactional
    public Doc convert(String planned, Principal by) {
        Doc pl = engine.get("pp", PpDocTypes.PLANORDER, planned, by);
        if (!"OPEN".equals(pl.status()) && !"FIRMED".equals(pl.status())) throw new PlatformException.Conflict("Planned order " + pl.number() + " is " + pl.status() + ".");
        String company = Data.str(pl.data(), "companyCode");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", Data.str(pl.data(), "material")); h.put("plant", Data.str(pl.data(), "plant")); h.put("companyCode", company); h.put("storageLocation", Data.str(pl.data(), "storageLocation")); h.put("qty", pl.data().get("qty"));
        h.put("docDate", LocalDate.now(clock).toString()); h.put("dueDate", Data.str(pl.data(), "dueDate")); h.put("currency", org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company " + company + " has no currency.")));
        h.put("note", "From planned order " + pl.number());
        if (Data.str(pl.data(), "mode") != null) h.put("mode", Data.str(pl.data(), "mode"));
        if (Data.str(pl.data(), "salesOrder") != null) h.put("salesOrder", Data.str(pl.data(), "salesOrder"));
        Doc ord = engine.create("pp", PpDocTypes.PRODORDER, h, List.of(), by);
        engine.transition("pp", PpDocTypes.PLANORDER, pl.number(), "convert", Map.of("order", ord.number()), by);
        engine.follow(pl, PpDocTypes.PRODORDER, ord.number(), company, by.username());
        return ord;
    }

    /** Collective conversion: every firmed planned order of the plant (and, unless {@code onlyFirmed}, every open proposal of an MRP run) becomes a production order, one by one in this transaction. Nothing is released, issued or posted. */
    @Transactional
    public List<Doc> convertAll(String plant, boolean onlyFirmed, Principal by) {
        List<String> todo = new ArrayList<>();
        for (Doc pl : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).limit(10000))) {
            if (!plant.equals(Data.str(pl.data(), "plant"))) continue;
            if ("FIRMED".equals(pl.status()) || (!onlyFirmed && "OPEN".equals(pl.status()) && Data.str(pl.data(), "run") != null)) todo.add(pl.number());
        }
        if (todo.isEmpty()) throw new PlatformException.Invalid("Plant " + plant + " has no " + (onlyFirmed ? "firmed " : "") + "planned order to convert.");
        java.util.Collections.sort(todo);
        List<Doc> out = new ArrayList<>();
        for (String n : todo) out.add(convert(n, by));
        return out;
    }

    /** Orders by status and the value sitting in work in progress. */
    public Map<String, Object> summary() {
        Map<String, Long> byStatus = new java.util.TreeMap<>();
        long wip = 0;
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).limit(10000))) {
            byStatus.merge(o.status(), 1L, Long::sum);
            if (List.of("RELEASED", "IN_PROGRESS", "TECO").contains(o.status())) wip += Data.lng(o.data(), "issuedValue") + Data.lng(o.data(), "activityValue") - Data.lng(o.data(), "receivedValue");
        }
        long open = stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PLANORDER).status("OPEN").limit(10000)).size();
        return Data.mapOf("ordersByStatus", new LinkedHashMap<>(byStatus), "openPlannedOrders", open, "wipValue", wip);
    }
}
