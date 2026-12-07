package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spare-parts requirement and reorder trigger of Plant Maintenance (PM-006). Requirement per material and plant = spares still to be issued on open maintenance orders
 * plus the spares of active maintenance plans that fall due within the horizon (calendar plans by date, meter plans when already due) and have no open order. It is compared
 * with what Materials Management can promise (stock less reservations). The shortfall, less what earlier spares requisitions still hold open, becomes ONE draft purchase
 * requisition created through the document engine as the user (MM stays the owner of requisitions, approval and ordering). MM's own reorder points for the same materials keep working;
 * this adds the demand that is known from maintenance but not yet reserved.
 */
@Service
public class SparesService {
    static final String NOTE = "Spares requirement of Plant Maintenance";
    private final RecordStores stores;
    private final StockApi stock;
    private final MaintenanceService maintenance;
    private final DocEngine engine;
    private final OrgDirectory org;
    private final com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory master;
    private final ConfigApi config;
    private final Clock clock;

    public SparesService(RecordStores stores, StockApi stock, MaintenanceService maintenance, DocEngine engine, OrgDirectory org, com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory master, ConfigApi config, Clock clock) {
        this.master = master; this.stores = stores; this.stock = stock; this.maintenance = maintenance; this.engine = engine; this.org = org; this.config = config; this.clock = clock;
    }

    private RecordStore store() { return stores.of("pm"); }

    public Map<String, Object> forecast(String plant, Integer horizonDays, Principal by) {
        long horizon = horizonDays != null ? horizonDays : Math.max(0, config.number(PmModuleConfig.Keys.SPARES_HORIZON_DAYS, null));
        LocalDate until = LocalDate.now(clock).plusDays(horizon);
        Map<String, long[]> need = new LinkedHashMap<>();           // material -> {open orders, plans}
        Map<String, List<String>> sources = new LinkedHashMap<>();
        for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.ORDER).limit(100000))) {
            if (!List.of("CREATED", "RELEASED").contains(o.status()) || !plant.equals(Data.str(o.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(o.data())) {
                long open = Qty.milli(l.get("qty")) - Data.lng(l, "issuedMilli");
                String m = Data.str(l, "material");
                // an order with its own reservation (pm.reservation.auto) already earmarks its parts, so what stock promises is net of them: count only what the reservation did not cover
                if (o.data().get("reservation") != null && o.data().get("reservationShortfall") instanceof List<?> sf)
                    open = Math.min(open, sf.stream().filter(x -> x instanceof Map<?, ?> mm && m.equals(mm.get("material"))).mapToLong(x -> ((Number) ((Map<?, ?>) x).get("qtyMilli")).longValue()).sum());
                if (open <= 0) continue;
                need.computeIfAbsent(m, k -> new long[2])[0] += open; sources.computeIfAbsent(m, k -> new ArrayList<>()).add(o.number());
            }
        }
        for (Doc p : maintenance.duePlans(LocalDate.now(clock), horizon)) {
            Doc eq = store().find(PmDocTypes.EQUIPMENT, Data.str(p.data(), "equipment")).orElse(null);
            if (eq == null || !plant.equals(Data.str(eq.data(), "plant"))) continue;
            for (Map<String, Object> l : maintenance.planning().nextCall(p).spares()) {
                long q = l.get("qty") == null ? 0 : Qty.milli(l.get("qty"));
                if (q <= 0) continue;
                String m = Data.str(l, "material");
                need.computeIfAbsent(m, k -> new long[2])[1] += q; sources.computeIfAbsent(m, k -> new ArrayList<>()).add(p.number());
            }
        }
        Map<String, Long> requested = openRequested(plant, by);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : need.entrySet()) {
            long required = e.getValue()[0] + e.getValue()[1], available = Math.max(0, stock.availableToPromise(e.getKey(), plant)), req = requested.getOrDefault(e.getKey(), 0L);
            long short1 = Math.max(0, required - available), toRequest = Math.max(0, short1 - req);
            rows.add(Data.mapOf("material", e.getKey(), "requiredMilli", required, "openOrdersMilli", e.getValue()[0], "plansMilli", e.getValue()[1], "availableMilli", available, "shortfallMilli", short1,
                    "alreadyRequestedMilli", req, "toRequestMilli", toRequest, "sources", sources.get(e.getKey())));
        }
        rows.sort(Comparator.comparing(r -> String.valueOf(r.get("material"))));
        return Data.mapOf("plant", plant, "horizonDays", horizon, "until", until.toString(), "rows", rows, "toRequest", rows.stream().filter(r -> Data.lng(r, "toRequestMilli") > 0).count());
    }

    /** Quantities held by open (draft or approved) requisitions that this service created for the plant. */
    private Map<String, Long> openRequested(String plant, Principal by) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Doc pr : engine.list("mm", MmDocTypes.PR, RecordStore.Query.of(MmDocTypes.PR).limit(100000), by)) {
            if (!plant.equals(Data.str(pr.data(), "plant")) || !List.of("DRAFT", "APPROVED").contains(pr.status()) || !String.valueOf(Data.str(pr.data(), "note")).startsWith(NOTE)) continue;
            for (Map<String, Object> l : Data.lines(pr.data())) out.merge(Data.str(l, "material"), Qty.milli(l.get("qty")), Long::sum);
        }
        return out;
    }

    /** Creates the draft requisition for what is short and not yet requested. */
    @Transactional
    public Doc requisition(String plant, String companyCode, Integer horizonDays, Principal by) {
        Map<String, Object> f = forecast(plant, horizonDays, by);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Object o : (List<?>) f.get("rows")) {
            @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
            if (Data.lng(r, "toRequestMilli") <= 0) continue;
            lines.add(Data.mapOf("material", r.get("material"), "qty", Qty.of(Data.lng(r, "toRequestMilli")), "uom", master.materialBaseUom(String.valueOf(r.get("material"))).orElse("EA"), "requiredDate", LocalDate.now(clock).toString()));
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Nothing is short for the maintenance spares requirement in plant " + plant + " (or it is already requested).");
        String cur = org.companyCurrency(companyCode).orElseThrow(() -> new PlatformException.Invalid("Company " + companyCode + " has no currency."));
        Map<String, Object> h = Data.mapOf("companyCode", companyCode, "plant", plant, "docDate", LocalDate.now(clock).toString(), "currency", cur, "requester", by.username(), "note", NOTE + " (" + f.get("horizonDays") + " day horizon)");
        return engine.create("mm", MmDocTypes.PR, h, lines, by);
    }

    /** The automatic reorder trigger: for every plant that has equipment, one draft requisition for what is short and not yet requested. Returns the requisition numbers by plant. */
    public Map<String, String> autoRequisitions(Principal by) {
        Map<String, String> plants = new java.util.TreeMap<>();
        for (Doc e : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).status("ACTIVE").limit(100000))) plants.putIfAbsent(Data.str(e.data(), "plant"), Data.str(e.data(), "companyCode"));
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> p : plants.entrySet()) {
            Map<String, Object> f = forecast(p.getKey(), null, by);
            if (Data.lng(f, "toRequest") <= 0) continue;
            out.put(p.getKey(), requisition(p.getKey(), p.getValue(), null, by).number());
        }
        return out;
    }
}
