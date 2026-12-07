package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.AwardTerms;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hand-off of an awarded sourcing event into purchasing beyond the order itself (SRC-013): the awarded price becomes a purchasing price condition valid for the contract term and the
 * agreed payment terms and lead time update the vendor's purchasing data; and the due lines of a scheduling agreement (SRC-009) are released as a purchase order. Everything is taken
 * from sourcing's published API; nothing is typed in again.
 */
@Service
public class AwardHandoffService {
    private final DocEngine engine;
    private final AwardTerms awards;
    private final ContractPricing contracts;
    private final Clock clock;

    public AwardHandoffService(DocEngine engine, AwardTerms awards, ContractPricing contracts, Clock clock) { this.engine = engine; this.awards = awards; this.contracts = contracts; this.clock = clock; }

    private List<Doc> list(String kind, Principal by, String key, String value) { return engine.list("mm", kind, RecordStore.Query.of(kind).data(key, value).limit(10000), by); }

    /** The documents an award produced: price conditions (one per awarded line) and the vendor purchasing data. */
    public record Handoff(String event, List<Doc> priceConditions, Doc vendorData, boolean alreadyDone) {}

    @Transactional
    public Handoff handOff(String event, Principal by) {
        AwardTerms.Award a = awards.award(event).orElseThrow(() -> new PlatformException.Conflict("Event " + event + " has no award (it must be in status AWARDED)."));
        List<Doc> done = list(MmAwardTypes.PRICECOND, by, "event", event);
        if (!done.isEmpty()) return new Handoff(event, done, list(MmAwardTypes.VENDORPURCH, by, "vendor", a.vendor()).stream().filter(v -> a.companyCode().equals(v.companyCode())).findFirst().orElse(null), true);
        LocalDate today = LocalDate.now(clock);
        LocalDate to = a.contract() == null ? today.plusDays(365) : contracts.contract(a.contract()).map(ContractPricing.Contract::validTo).orElse(today.plusDays(365));
        if (to.isBefore(today)) to = today;
        List<Doc> made = new ArrayList<>();
        for (AwardTerms.Line l : a.lines()) {
            for (Doc old : list(MmAwardTypes.PRICECOND, by, "material", l.material())) {
                if ("ACTIVE".equals(old.status()) && a.vendor().equals(Data.str(old.data(), "vendor")) && a.companyCode().equals(old.companyCode()) && java.util.Objects.equals(blank(Data.str(old.data(), "plant")), blank(a.plant())))
                    engine.transition("mm", MmAwardTypes.PRICECOND, old.number(), "supersede", Map.of(), by);
            }
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", a.companyCode()); h.put("vendor", a.vendor()); h.put("material", l.material()); if (blank(a.plant()) != null) h.put("plant", a.plant());
            h.put("currency", a.currency()); h.put("uom", l.uom()); h.put("unitPrice", l.unitPrice()); h.put("validFrom", today.toString()); h.put("validTo", to.toString());
            h.put("source", "AWARD"); h.put("event", a.event()); if (a.contract() != null) h.put("contract", a.contract());
            made.add(engine.create("mm", MmAwardTypes.PRICECOND, h, null, by));
        }
        Map<String, Object> vd = new LinkedHashMap<>();
        Doc existing = list(MmAwardTypes.VENDORPURCH, by, "vendor", a.vendor()).stream().filter(v -> a.companyCode().equals(v.companyCode())).findFirst().orElse(null);
        if (existing != null) vd.putAll(existing.data());
        vd.put("vendor", a.vendor()); vd.put("companyCode", a.companyCode()); vd.put("lastEvent", a.event());
        if (a.contract() != null) vd.put("lastContract", a.contract());
        if (a.paymentTerms() != null && !a.paymentTerms().isBlank()) vd.put("paymentTerms", a.paymentTerms());
        vd.put("leadTimeDays", (long) a.leadTimeDays());
        Doc vendorData = existing == null ? engine.create("mm", MmAwardTypes.VENDORPURCH, vd, null, by) : engine.update("mm", MmAwardTypes.VENDORPURCH, existing.number(), vd, null, existing.version(), by);
        return new Handoff(event, made, vendorData, false);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    /**
     * The price that applies to a vendor, material and quantity on a date from the active price conditions: the one for the plant if there is one, else the general one; the scale
     * with the largest from-quantity not above the quantity, else the base price. Empty when no condition applies.
     */
    public Map<String, Object> priceFor(String vendor, String material, Object qty, String plant, LocalDate on, Principal by) {
        long q = Qty.milli(qty);
        Doc best = null;
        for (Doc c : list(MmAwardTypes.PRICECOND, by, "material", material)) {
            if (!"ACTIVE".equals(c.status()) || !vendor.equals(Data.str(c.data(), "vendor"))) continue;
            if (on.isBefore(LocalDate.parse(Data.str(c.data(), "validFrom"))) || on.isAfter(LocalDate.parse(Data.str(c.data(), "validTo")))) continue;
            String p = blank(Data.str(c.data(), "plant"));
            if (p != null && !p.equals(plant)) continue;
            if (best == null || (p != null && blank(Data.str(best.data(), "plant")) == null)) best = c;
        }
        if (best == null) return Map.of();
        long price = Data.lng(best.data(), "unitPrice"), from = -1;
        for (Map<String, Object> s : Data.lines(best.data())) { long f = Qty.milli(s, "fromQty"); if (f <= q && f > from) { from = f; price = Data.lng(s, "unitPrice"); } }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("condition", best.number()); out.put("unitPrice", price); out.put("scaleFromMilli", Math.max(from, 0)); out.put("validTo", Data.str(best.data(), "validTo")); out.put("source", Data.str(best.data(), "source"));
        return out;
    }

    /** Draft purchase order for every open line of a scheduling agreement due on or before {@code upTo}, each with its scheduled delivery date and the agreed price; the lines are marked released. */
    @Transactional
    public Doc releaseSchedule(String contract, String plant, LocalDate upTo, Principal by) {
        ContractPricing.Contract c = contracts.contract(contract).orElseThrow(() -> new PlatformException.Invalid("Contract " + contract + " does not exist."));
        if (!"ACTIVE".equals(c.status())) throw new PlatformException.Conflict("Contract " + c.number() + " is " + c.status() + ", not ACTIVE.");
        if (plant == null || plant.isBlank()) throw new PlatformException.Invalid("Name the plant the schedule is delivered to.");
        if (!by.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        LocalDate today = LocalDate.now(clock);
        List<ContractPricing.ScheduleLine> due = contracts.schedule(contract).stream().filter(s -> "OPEN".equals(s.status()) && !s.date().isAfter(upTo)).toList();
        if (due.isEmpty()) throw new PlatformException.Conflict("No open schedule line of " + contract + " is due on or before " + upTo + ".");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (ContractPricing.ScheduleLine s : due) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", s.material()); o.put("qty", Qty.of(s.qtyMilli())); o.put("uom", s.uom()); o.put("unitPrice", contracts.priceFor(c.number(), c.vendor(), s.material(), today));
            o.put("deliveryDate", s.date().toString()); o.put("contract", c.number());
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", c.companyCode()); h.put("plant", plant); h.put("vendor", c.vendor()); h.put("docDate", today.toString()); h.put("currency", c.currency());
        h.put("note", "Schedule release of " + c.number() + " up to " + upTo);
        Doc po = engine.create("mm", MmDocTypes.PO, h, lines, by);
        contracts.markScheduleReleased(c.number(), due.stream().map(ContractPricing.ScheduleLine::lineNo).toList(), po.number(), by.username());
        engine.follow(engine.get("src", "CONTRACT", c.number(), by), "MM_PO", po.number(), c.companyCode(), by.username());
        return po;
    }
}
