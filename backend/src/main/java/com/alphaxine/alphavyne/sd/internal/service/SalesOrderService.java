package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdConfigKeys;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Service;

/**
 * Quotation and sales-order rules: validation and pricing, the confirmation checks (customer credit exposure against the credit profile, availability against stock minus
 * other open orders) and the order's delivery / billing progress, which deliveries, billings and returns update.
 */
@Service
public class SalesOrderService {
    private final RecordStores stores;
    private final OrgDirectory org;
    private final PricingService pricing;
    private final ConfigApi config;
    private final ReceivablesApi receivables;
    private final StockApi stock;
    private final AuditLog audit;
    private final Clock clock;
    private final java.util.List<com.alphaxine.alphavyne.mm.api.SupplyForecast> supply;
    /** Call-offs of framework contracts (SD-003); built from the same collaborators, so the constructor signature is unchanged. */
    private final ContractService contracts;
    /** Export screening at confirmation (SD-011) with the restriction-list adapter. */
    private final ExportCompliance export;

    public SalesOrderService(RecordStores stores, OrgDirectory org, PricingService pricing, ConfigApi config, ReceivablesApi receivables, StockApi stock, AuditLog audit, Clock clock, java.util.List<com.alphaxine.alphavyne.mm.api.SupplyForecast> supply) {
        this.supply = supply;
        this.stores = stores;
        this.org = org;
        this.pricing = pricing;
        this.config = config;
        this.receivables = receivables;
        this.stock = stock;
        this.audit = audit;
        this.clock = clock;
        this.contracts = new ContractService(stores, config, clock);
        this.export = new ExportCompliance(java.util.List.of(new ExportCompliance.ListScreening(stores)), config);
    }

    RecordStore store() { return stores.of("sd"); }

    // ---- quotation and order documents ----------------------------------------------------------------------------------------------------

    Doc beforeSave(Doc d, boolean quotation) {
        List<String> errors = new ArrayList<>();
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        if (local != null && !local.equals(d.currency())) errors.add("Sales documents are in the company currency (" + local + "); foreign-currency orders are not supported yet.");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        if (quotation && Data.str(d.data(), "validUntil") != null && LocalDate.parse(Data.str(d.data(), "validUntil")).isBefore(date)) errors.add("The quotation cannot be valid until a date before its own date.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        List<Map<String, Object>> toPrice = new ArrayList<>(lines);
        long contractTotal = !quotation && Data.str(d.data(), "contract") != null ? contracts.priceCallOff(d, lines, toPrice, date, errors) : 0;
        long total = contractTotal + pricing.priceLines(toPrice, Data.str(d.data(), "customer"), date, d.currency(), errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (!quotation && Data.str(d.data(), "contract") != null) { Doc probe = d.withData(withLines(d.data(), lines)); contracts.enforceOverrun(probe); }
        if (!quotation) for (Map<String, Object> l : lines) { l.put("deliveredMilli", 0L); l.put("billedMilli", 0L); l.put("returnedMilli", 0L); }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        return d.withData(m).withAmount(total);
    }

    private static Map<String, Object> withLines(Map<String, Object> data, List<Map<String, Object>> lines) {
        Map<String, Object> m = new LinkedHashMap<>(data);
        m.put("lines", lines);
        return m;
    }

    Doc onOrderTransition(Doc so, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "confirm": contracts.enforceOverrun(so); return confirm(export.atConfirmation(so), by);
            case "export_release": return export.release(so, Data.str(params, "note"), by.username());
            case "credit_release": {
                if (!Data.bool(so.data(), "creditBlocked")) throw new PlatformException.Invalid("Order " + so.number() + " has no credit block to release.");
                audit.record(AuditEvent.of(by.username(), "sd", "CREDIT_RELEASED", "SD_ORDER", so.number()).withDetail("exposure " + Data.lng(so.data(), "creditExposure") + " limit " + Data.lng(so.data(), "creditLimit")));
                return so.put("creditBlocked", false).put("creditStatus", "RELEASED").put("creditReleasedBy", by.username());
            }
            case "cancel": {
                for (Map<String, Object> l : Data.lines(so.data())) if (Data.lng(l, "deliveredMilli") > 0) throw new PlatformException.Invalid("Goods were already delivered against line " + Data.lng(l, "lineNo") + "; the order cannot be cancelled.");
                return so;
            }
            default: return so;
        }
    }

    // ---- confirmation: availability and credit ------------------------------------------------------------------------------------------------

    /** Open order value of a customer that is not yet billed (ordered minus billed quantity at the order price), excluding one order. */
    public long openOrderValue(String company, String customer, String exceptOrder) {
        long total = 0;
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).company(company).partner(customer).limit(10_000))) {
            if (o.number().equals(exceptOrder) || !List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED").contains(o.status())) continue;
            for (Map<String, Object> l : Data.lines(o.data())) total += Qty.value(Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "billedMilli")), Data.lng(l, "unitPrice"));
        }
        return total;
    }

    /** Quantity of a material in a plant already promised to other open orders and not yet delivered. */
    long committed(String plant, String material, String exceptOrder) {
        long total = 0;
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).limit(10_000))) {
            if (o.number().equals(exceptOrder) || !List.of("OPEN", "PARTIALLY_DELIVERED").contains(o.status()) || !plant.equals(Data.str(o.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(o.data())) if (material.equals(Data.str(l, "material"))) total += Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli"));
        }
        return total;
    }

    /** The answer of an availability check: AVAILABLE now, SCHEDULED (covered by open supply on a date), CAPABLE (could be produced by a date), LATE (a date, but after the requested one) or SHORT. */
    public record Promise(String status, LocalDate date, long freeNowMilli, String source) {}

    /**
     * Availability to promise. Free now = stock minus open reservations minus quantity promised to other open orders. If that does not cover the need, expected receipts
     * (open purchase and production orders) are added in date order until it does: that date is the promise. If supply is not enough either, Production is asked when it
     * could make it with its capacity (capable to promise).
     */
    public Promise promise(String material, String plant, long needMilli, LocalDate requested, String exceptOrder, String company) {
        long free = stock.availableToPromise(material, plant) - committed(plant, material, exceptOrder);
        LocalDate today = LocalDate.now(clock);
        if (free >= needMilli) return new Promise("AVAILABLE", today, free, null);
        long running = free;
        if (config.bool(SdConfigKeys.ATP_SUPPLY, company)) {
            List<com.alphaxine.alphavyne.mm.api.SupplyForecast.Receipt> all = new ArrayList<>();
            for (var f : supply) all.addAll(f.receipts(material, plant));
            all.sort(java.util.Comparator.comparing(com.alphaxine.alphavyne.mm.api.SupplyForecast.Receipt::date));
            for (var r : all) {
                running += r.qtyMilli();
                if (running >= needMilli) {
                    LocalDate d = r.date().isBefore(today) ? today : r.date();
                    return new Promise(requested != null && d.isAfter(requested) ? "LATE" : "SCHEDULED", d, free, r.source());
                }
            }
        }
        if (config.bool(SdConfigKeys.ATP_CTP, company)) {
            long open = needMilli - Math.max(running, 0);
            for (var f : supply) {
                var d = f.capableToProduce(material, plant, open, today);
                if (d.isPresent()) return new Promise(requested != null && d.get().isAfter(requested) ? "LATE" : "CAPABLE", d.get(), free, "production capacity");
            }
        }
        return new Promise("SHORT", null, free, null);
    }

    public record CreditView(String customer, long limit, String mode, boolean hold, long receivables, long openOrders, long exposure, boolean profile) {}

    public CreditView credit(String company, String customer, long extra, String exceptOrder) {
        Doc prof = store().find("ref." + SdDocTypes.CREDIT_PROFILE, customer).filter(p -> "ACTIVE".equals(p.status())).orElse(null);
        long ar = receivables.openBalanceLocal(company, customer), open = openOrderValue(company, customer, exceptOrder);
        return new CreditView(customer, prof == null ? 0 : Data.lng(prof.data(), "limit"), prof == null ? null : Data.str(prof.data(), "mode"), prof != null && Data.bool(prof.data(), "hold"), ar, open, ar + open + extra, prof != null);
    }

    private Doc confirm(Doc so, Principal by) {
        String plant = Data.str(so.data(), "plant"), customer = Data.str(so.data(), "customer");
        boolean block = config.bool(SdConfigKeys.ATP_BLOCK, so.companyCode()), blockLate = config.bool(SdConfigKeys.ATP_BLOCK_LATE, so.companyCode());
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(so.data());
        boolean short_ = false;
        String requested = Data.str(so.data(), "requestedDate");
        for (Map<String, Object> l : lines) {
            String mat = Data.str(l, "material");
            long need = Qty.milli(l, "qty");
            Promise p = promise(mat, plant, need, requested == null ? null : LocalDate.parse(requested), so.number(), so.companyCode());
            l.put("atpStatus", p.status()); l.put("atpFreeMilli", p.freeNowMilli());
            if (p.date() != null) l.put("atpDate", p.date().toString());
            if (p.source() != null) l.put("atpSource", p.source());
            if (p.status().equals("SHORT")) { short_ = true; if (block) errors.add("Line " + Data.lng(l, "lineNo") + " (" + mat + "): " + Qty.text(need) + " ordered but only " + Qty.text(Math.max(p.freeNowMilli(), 0)) + " is free in plant " + plant + " after other open orders, and no supply or capacity is known that would cover it."); }
            if (p.status().equals("LATE") && blockLate) errors.add("Line " + Data.lng(l, "lineNo") + " (" + mat + "): the earliest promise date " + p.date() + " is later than the requested " + requested + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc out = so.put("lines", lines).put("atpShortage", short_);
        String status = "NO_PROFILE";
        boolean blocked = false;
        long exposure = 0, limit = 0;
        if (config.bool(SdConfigKeys.CREDIT_ENFORCE, so.companyCode())) {
            CreditView c = credit(so.companyCode(), customer, so.amount(), so.number());
            exposure = c.exposure(); limit = c.limit();
            if (c.profile()) {
                boolean over = c.hold() || c.exposure() > c.limit();
                status = !over ? "OK" : "BLOCK".equals(c.mode()) || c.hold() ? "BLOCKED" : "WARNING";
                blocked = "BLOCKED".equals(status);
                if (over) audit.record(AuditEvent.of(by.username(), "sd", "CREDIT_CHECK_" + status, "SD_ORDER", so.number()).withDetail("exposure " + c.exposure() + " limit " + c.limit() + (c.hold() ? " (customer on hold)" : "")));
            }
        }
        return out.put("creditStatus", status).put("creditBlocked", blocked).put("creditExposure", exposure).put("creditLimit", limit);
    }

    // ---- progress (called by delivery, billing, return) ------------------------------------------------------------------------------------------

    /** Row-locks the order, applies {@code change} to its lines, recomputes the status and saves. */
    Doc updateOrder(String number, String actor, UnaryOperator<List<Map<String, Object>>> change) {
        Doc so = store().findForUpdate(SdDocTypes.ORDER, number).orElseThrow(() -> new PlatformException.Invalid("Sales order " + number + " does not exist."));
        List<Map<String, Object>> lines = change.apply(Data.lines(so.data()));
        boolean allDelivered = true, allBilled = true, any = false;
        for (Map<String, Object> l : lines) {
            long q = Data.lng(l, "qtyMilli"), dv = Data.lng(l, "deliveredMilli"), b = Data.lng(l, "billedMilli");
            if (dv < q) allDelivered = false;
            if (b < dv || b < q) allBilled = false;
            if (dv > 0) any = true;
        }
        String status = so.status();
        if (List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED", "CLOSED").contains(status)) status = allDelivered && allBilled ? "CLOSED" : allDelivered ? "DELIVERED" : any ? "PARTIALLY_DELIVERED" : "OPEN";
        Map<String, Object> m = new LinkedHashMap<>(so.data());
        m.put("lines", lines);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store().update(new Doc(so.id(), so.kind(), so.number(), so.companyCode(), status, so.partnerId(), so.docDate(), so.currency(), so.amount(), m, so.createdBy(), so.createdAt(), actor, at, so.version()))) {
            throw new PlatformException.Conflict("Sales order " + number + " was changed concurrently; retry.");
        }
        if (!status.equals(so.status())) audit.record(AuditEvent.of(actor, "sd", "ORDER_STATUS_" + status, "SD_ORDER", number).withDetail("from " + so.status()));
        return store().find(SdDocTypes.ORDER, number).orElseThrow();
    }
}
