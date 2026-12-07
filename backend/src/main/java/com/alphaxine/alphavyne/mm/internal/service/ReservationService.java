package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Material reservations (MM-014): an earmark of plant stock for a cost object (cost centre, project, production order, maintenance order). The cost object is
 * validated against the module that owns it; the reservation must be covered by stock not already earmarked (unless configured otherwise); goods issues
 * against it consume it, and goods issues without it cannot take earmarked stock.
 */
@Service
public class ReservationService implements ReservationApi {
    public static final String SOURCE_RESV = "MM_RESV";
    private final RecordStores stores;
    private final StockService stock;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final List<CostObjectCheck> checks;
    private final DocumentLinks links;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;

    public ReservationService(RecordStores stores, StockService stock, ConfigApi config, OrgDirectory org, List<CostObjectCheck> checks, DocumentLinks links, NumberingApi numbering, AuditLog audit, Clock clock) {
        this.numbering = numbering;
        this.audit = audit;
        this.clock = clock;
        this.stores = stores;
        this.stock = stock;
        this.config = config;
        this.org = org;
        this.checks = checks;
        this.links = links;
    }

    RecordStore store() { return stores.of("mm"); }

    Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String type = Data.str(d.data(), "costObjectType"), obj = Data.str(d.data(), "costObject"), plant = Data.str(d.data(), "plant");
        errors.addAll(costObjectErrors(type, obj, d.companyCode()));
        Set<String> seen = new HashSet<>();
        Map<String, Long> wanted = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            long q = Qty.milli(l, "qty");
            if (!seen.add(m)) errors.add("Material " + m + " appears twice on this reservation.");
            if (q <= 0) errors.add("Material " + m + ": the reserved quantity must be greater than zero.");
            wanted.merge(m, q, Long::sum);
            l.putIfAbsent("issuedMilli", 0L);
            lines.add(l);
        }
        if (!config.bool(MmConfigKeys.SKIP_RESV_CHECK, null)) {
            for (var e : wanted.entrySet()) {
                long phys = stock.available(e.getKey(), plant), others = stock.reservedMilli(e.getKey(), plant, d.number());
                if (phys - others < e.getValue()) errors.add("Material " + e.getKey() + " in plant " + plant + ": " + Qty.text(phys) + " in stock, " + Qty.text(others) + " already reserved; "
                        + Qty.text(Math.max(0, phys - others)) + " can be reserved, not " + Qty.text(e.getValue()) + " (config " + MmConfigKeys.SKIP_RESV_CHECK + " switches this check off).");
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        return d.withData(m);
    }

    private List<String> costObjectErrors(String type, String obj, String companyCode) {
        List<String> errors = new ArrayList<>();
        try {
            if ("COST_CENTER".equals(type)) {
                if (!org.costCentreExists(obj)) errors.add("Cost centre " + obj + " does not exist or is inactive.");
            } else {
                CostObjectCheck c = checks.stream().filter(x -> x.type().equals(type)).findFirst().orElse(null);
                if (c == null) errors.add("Cost object type " + type + " cannot be validated here: the module that owns it is not available.");
                else c.validate(obj, companyCode);
            }
        } catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
        return errors;
    }

    /** Checks an issue document line against the reservation. Returns the reservation. */
    Doc checkIssue(String number, String plant, String costObject, String material, long qty, String companyCode) {
        Doc r = store().find(MmDocTypes.RESV, number).orElseThrow(() -> new PlatformException.Invalid("Reservation " + number + " does not exist."));
        if (!r.status().equals("OPEN") && !r.status().equals("PARTIALLY_ISSUED")) throw new PlatformException.Invalid("Reservation " + number + " is " + r.status() + "; nothing can be issued against it.");
        if (!plant.equals(Data.str(r.data(), "plant"))) throw new PlatformException.Invalid("Reservation " + number + " is for plant " + Data.str(r.data(), "plant") + ", not " + plant + ".");
        if (!companyCode.equals(r.companyCode())) throw new PlatformException.Invalid("Reservation " + number + " belongs to company " + r.companyCode() + ".");
        if (costObject != null && !costObject.equals(Data.str(r.data(), "costObject"))) throw new PlatformException.Invalid("Reservation " + number + " is for " + Data.str(r.data(), "costObject") + ", not " + costObject + ".");
        for (Map<String, Object> l : Data.lines(r.data())) {
            if (!material.equals(Data.str(l, "material"))) continue;
            long open = Qty.milli(l, "qty") - Data.lng(l, "issuedMilli");
            if (qty > open) throw new PlatformException.Invalid("Reservation " + number + " has only " + Qty.text(open) + " of material " + material + " open; cannot issue " + Qty.text(qty) + ".");
            return r;
        }
        throw new PlatformException.Invalid("Material " + material + " is not on reservation " + number + ".");
    }

    /** Records what an issue consumed and moves the reservation along (OPEN, PARTIALLY_ISSUED, ISSUED); links the issue document. */
    void consume(String number, Map<String, Long> issued, String moveNumber, String actor) { consume(number, issued, MovementService.SOURCE_MOVE, moveNumber, actor); }

    private void consume(String number, Map<String, Long> issued, String targetType, String targetId, String actor) {
        Doc r = store().findForUpdate(MmDocTypes.RESV, number).orElseThrow();
        List<Map<String, Object>> lines = Data.lines(r.data());
        boolean allDone = true;
        for (Map<String, Object> l : lines) {
            Long q = issued.get(Data.str(l, "material"));
            if (q != null) l.put("issuedMilli", Data.lng(l, "issuedMilli") + q);
            if (Data.lng(l, "issuedMilli") < Qty.milli(l, "qty")) allDone = false;
        }
        Map<String, Object> m = new LinkedHashMap<>(r.data());
        m.put("lines", lines);
        String status = allDone ? "ISSUED" : "PARTIALLY_ISSUED";
        store().update(new Doc(r.id(), r.kind(), r.number(), r.companyCode(), status, r.partnerId(), r.docDate(), r.currency(), r.amount(), m, r.createdBy(), r.createdAt(), actor, java.time.Instant.now(), r.version()));
        links.link(new DocumentRef(SOURCE_RESV, number), new DocumentRef(targetType, targetId), DocumentLinks.Kind.FOLLOW_ON, r.companyCode(), actor);
    }

    /** Open reservations with what is still to issue and whether stock covers it. */
    public List<Map<String, Object>> open(String plant, String material) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(MmDocTypes.RESV).limit(10000))) {
            if (!r.status().equals("OPEN") && !r.status().equals("PARTIALLY_ISSUED")) continue;
            if (plant != null && !plant.equals(Data.str(r.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(r.data())) {
                String m = Data.str(l, "material");
                if (material != null && !material.equals(m)) continue;
                long open = Qty.milli(l, "qty") - Data.lng(l, "issuedMilli");
                if (open <= 0) continue;
                out.add(Data.mapOf("reservation", r.number(), "status", r.status(), "plant", Data.str(r.data(), "plant"), "costObjectType", Data.str(r.data(), "costObjectType"), "costObject", Data.str(r.data(), "costObject"),
                        "requiredDate", Data.str(r.data(), "requiredDate"), "material", m, "openMilli", open, "plantStockMilli", stock.available(m, Data.str(r.data(), "plant"))));
            }
        }
        return out;
    }

    // ---- ReservationApi: reservations raised by Production and Plant Maintenance (MM-014) -----------------------------------------------------

    private static boolean open(Doc r) { return r.status().equals("OPEN") || r.status().equals("PARTIALLY_ISSUED"); }

    private Optional<Doc> openOf(String type, String object) {
        for (Doc r : store().list(RecordStore.Query.of(MmDocTypes.RESV).data("costObject", object).limit(1000)))
            if (open(r) && type.equals(Data.str(r.data(), "costObjectType"))) return Optional.of(r);
        return Optional.empty();
    }

    @Override public Optional<String> openReservation(String costObjectType, String costObject) { return openOf(costObjectType, costObject).map(Doc::number); }

    @Override
    public Reserved reserve(Request q, String actor) {
        List<String> errors = costObjectErrors(q.costObjectType(), q.costObject(), q.companyCode());
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Optional<Doc> existing = openOf(q.costObjectType(), q.costObject());
        if (existing.isPresent()) {
            List<Line> kept = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(existing.get().data())) kept.add(new Line(Data.str(l, "material"), Qty.milli(l, "qty")));
            return new Reserved(existing.get().number(), false, kept, List.of());
        }
        Map<String, Long> wanted = new LinkedHashMap<>();
        for (Line l : q.lines()) if (l.qtyMilli() > 0) wanted.merge(l.material(), l.qtyMilli(), Long::sum);
        boolean skip = config.bool(MmConfigKeys.SKIP_RESV_CHECK, null);
        List<Line> take = new ArrayList<>(), short1 = new ArrayList<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (var e : wanted.entrySet()) {
            long free = skip ? e.getValue() : Math.max(0, stock.available(e.getKey(), q.plant()) - stock.reservedMilli(e.getKey(), q.plant(), null));
            long t = Math.min(e.getValue(), free);
            if (e.getValue() > t) short1.add(new Line(e.getKey(), e.getValue() - t));
            if (t <= 0) continue;
            take.add(new Line(e.getKey(), t));
            lines.add(new LinkedHashMap<>(Data.mapOf("material", e.getKey(), "qty", Qty.of(t), "issuedMilli", 0L)));
        }
        if (lines.isEmpty()) return new Reserved(null, false, List.of(), short1);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("companyCode", q.companyCode()); data.put("plant", q.plant()); if (q.storageLocation() != null) data.put("storageLocation", q.storageLocation());
        data.put("costObjectType", q.costObjectType()); data.put("costObject", q.costObject()); data.put("requiredDate", q.requiredDate().toString());
        data.put("note", q.note() == null ? "Created automatically" : q.note()); data.put("auto", true); data.put("lines", lines);
        Instant at = Instant.now(clock);
        Doc d = store().insert(new Doc(0, MmDocTypes.RESV, numbering.next("MM_" + MmDocTypes.RESV, "*", 0), q.companyCode(), "OPEN", null, q.requiredDate(), null, 0, data, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "mm", MmDocTypes.RESV + "_CREATED", "MM_" + MmDocTypes.RESV, d.number()).withAfter(Data.mapOf("number", d.number(), "status", "OPEN"))
                .withDetail("Reserved automatically for " + q.costObjectType() + " " + q.costObject()));
        links.link(new DocumentRef(q.costObjectType().equals("MAINTENANCE_ORDER") ? "PM_ORDER" : "PP_PRODORDER", q.costObject()), new DocumentRef(SOURCE_RESV, d.number()), DocumentLinks.Kind.FOLLOW_ON, q.companyCode(), actor);
        return new Reserved(d.number(), true, take, short1);
    }

    @Override
    public void consume(String reservation, String material, long qtyMilli, String issuedByType, String issuedById, String actor) {
        Doc r = store().find(MmDocTypes.RESV, reservation).orElse(null);
        if (r == null || !open(r) || qtyMilli <= 0) return;
        for (Map<String, Object> l : Data.lines(r.data())) {
            if (!material.equals(Data.str(l, "material"))) continue;
            long openQty = Qty.milli(l, "qty") - Data.lng(l, "issuedMilli");
            if (openQty <= 0) return;
            consume(reservation, Map.of(material, Math.min(openQty, qtyMilli)), issuedByType, issuedById, actor);
            return;
        }
    }

    @Override
    public void release(String costObjectType, String costObject, String reason, String actor) {
        Optional<Doc> o = openOf(costObjectType, costObject);
        if (o.isEmpty()) return;
        Doc r = store().findForUpdate(MmDocTypes.RESV, o.get().number()).orElseThrow();
        if (!open(r)) return;
        String status = r.status().equals("OPEN") ? "CANCELLED" : "CLOSED";
        Map<String, Object> m = new LinkedHashMap<>(r.data());
        m.put("releaseReason", reason);
        store().update(new Doc(r.id(), r.kind(), r.number(), r.companyCode(), status, r.partnerId(), r.docDate(), r.currency(), r.amount(), m, r.createdBy(), r.createdAt(), actor, Instant.now(clock), r.version()));
        audit.record(AuditEvent.of(actor, "mm", MmDocTypes.RESV + "_" + status, "MM_" + MmDocTypes.RESV, r.number()).withAfter(Data.mapOf("number", r.number(), "status", status)).withDetail(reason));
    }
}
