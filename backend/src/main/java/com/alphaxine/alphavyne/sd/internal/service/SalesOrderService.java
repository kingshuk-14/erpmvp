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
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW2;
import com.alphaxine.alphavyne.sd.api.SdW3;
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
    /** Foreign-currency rules (WP-06). */
    private final FxSupport fx;
    /** Credit risk classes (SD-044), applied at confirmation while sd.credit.risk_rules_enabled is on. */
    private final SdCreditRules creditRules;
    private final SdB2Rules b2;
    /** Customer hierarchy for the credit account (SD-006); no document engine needed. */
    private final SdW1Service w1;

    public SalesOrderService(RecordStores stores, OrgDirectory org, PricingService pricing, ConfigApi config, ReceivablesApi receivables, StockApi stock, AuditLog audit, Clock clock, java.util.List<com.alphaxine.alphavyne.mm.api.SupplyForecast> supply, FxSupport fx) {
        this.fx = fx;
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
        this.creditRules = new SdCreditRules(stores, config, receivables, clock);
        this.b2 = new SdB2Rules(stores, config, clock);
        this.w1 = new SdW1Service(stores, config, (java.util.function.Supplier<com.alphaxine.alphavyne.platform.records.api.DocEngine>) () -> null);
        this.export = new ExportCompliance(java.util.List.of(new ExportCompliance.ListScreening(stores)), config);
    }

    private SdW3Service w3;

    /** SD-041, SD-029: availability checking groups and variant configuration; optional, so that the service still builds without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW3(SdW3Service w3) { this.w3 = w3; }

    private SdW4Service w4;

    /** SD-002, SD-018, SD-031: customer defaults, item categories and revenue dimensions of wave W4; optional, so that the service still builds without them. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW4(SdW4Service w4) { this.w4 = w4; }

    RecordStore store() { return stores.of("sd"); }

    public SdCreditRules creditRules() { return creditRules; }

    /** Wave B2: a message when the order is blocked for "billing" or "delivery" (only while sd.blocks.enabled), else null. */
    String b2Block(Doc so, String purpose) { return b2.blocked(so, purpose); }

    // ---- quotation and order documents ----------------------------------------------------------------------------------------------------

    Doc beforeSave(Doc d, boolean quotation) {
        List<String> errors = new ArrayList<>();
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        boolean foreign = local != null && !local.equals(d.currency());
        Map<String, Object> fxData = new LinkedHashMap<>();
        if (foreign && !fx.enabled(d.companyCode())) errors.add("Sales documents are in the company currency (" + local + "); foreign-currency orders are not supported yet.");
        else if (foreign && !quotation) {
            try {
                FxSupport.DocRate r = fx.resolve(d.companyCode(), d.currency(), date, Data.str(d.data(), "rate"));
                fxData.put("docRate", r.rate().toPlainString()); fxData.put("rateType", "M"); fxData.put("rateSource", r.source()); fxData.put("rateDate", date.toString()); fxData.put("localCurrency", local);
            } catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
        } else if (!foreign && !quotation && Data.str(d.data(), "rate") != null) errors.add("An exchange rate only applies to an order in a foreign currency.");
        if (quotation && Data.str(d.data(), "validUntil") != null && LocalDate.parse(Data.str(d.data(), "validUntil")).isBefore(date)) errors.add("The quotation cannot be valid until a date before its own date.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        List<Map<String, Object>> toPrice = new ArrayList<>(lines);
        long contractTotal = !quotation && Data.str(d.data(), "contract") != null ? contracts.priceCallOff(d, lines, toPrice, date, errors) : 0;
        java.util.function.LongUnaryOperator fromLocal = null;
        if (foreign && fx.enabled(d.companyCode()) && config.bool(SdW2.CFG_FX_PRICE, d.companyCode())) {   // W2 SD-036: a base price in the company currency converted at the document rate
            try {
                java.math.BigDecimal rate = fxData.get("docRate") != null ? new java.math.BigDecimal((String) fxData.get("docRate")) : fx.resolve(d.companyCode(), d.currency(), date, null).rate();
                fromLocal = v -> fx.fromLocal(d.companyCode(), d.currency(), v, rate);
            } catch (PlatformException.Invalid e) { /* no rate: only conditions in the document currency apply, as before */ }
        }
        if (w4 != null) { w4.checkCategories(d.companyCode(), lines, errors); w4.checkDimensions(d.companyCode(), d.data(), errors); }
        long total = contractTotal + pricing.priceLines(toPrice, Data.str(d.data(), "customer"), date, d.currency(), errors, foreign, fromLocal, local);
        if (w3 != null) total += w3.applyVariants(lines, d.companyCode(), errors);
        if (w4 != null) total = w4.applyCategories(d.companyCode(), lines, total);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (!quotation && Data.str(d.data(), "contract") != null) { Doc probe = d.withData(withLines(d.data(), lines)); contracts.enforceOverrun(probe); }
        if (!quotation) for (Map<String, Object> l : lines) { l.put("deliveredMilli", 0L); l.put("billedMilli", 0L); l.put("returnedMilli", 0L); }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (w4 != null && !quotation) m = new LinkedHashMap<>(w4.customerDefaults(d.companyCode(), m));
        m.put("lines", lines);
        if (foreign && !quotation) {
            m.putAll(fxData);
            m.put("amountLocal", fx.toLocal(d.companyCode(), d.currency(), total, new java.math.BigDecimal((String) fxData.get("docRate"))));
        } else { m.remove("docRate"); m.remove("rateType"); m.remove("rateSource"); m.remove("rateDate"); m.remove("amountLocal"); m.remove("localCurrency"); }
        return d.withData(m).withAmount(total);
    }

    /** The company currency of a company code (Sales documents post in it; deliveries and returns move stock at cost in it). */
    String localCurrency(String company) { return fx.local(company); }

    /** Wave B1: prices lines that a change document adds to a confirmed order (customer, date and currency of the order; an entered price is kept, a blank one comes from the conditions). Returns the value added. */
    long priceAddedLines(Doc so, List<Map<String, Object>> added, List<String> errors) {
        LocalDate date = LocalDate.parse(Data.str(so.data(), "docDate"));
        boolean foreign = !so.currency().equals(fx.local(so.companyCode()));
        return pricing.priceLines(added, Data.str(so.data(), "customer"), date, so.currency(), errors, foreign);
    }

    /** An amount in the currency of {@code order} in the company currency, at the order's document rate (exposure and limits are always checked in the company currency). */
    long toLocal(Doc order, long amount) {
        String rate = Data.str(order.data(), "docRate");
        if (rate == null || order.currency().equals(fx.local(order.companyCode()))) return amount;
        return fx.toLocal(order.companyCode(), order.currency(), amount, new java.math.BigDecimal(rate));
    }

    private static Map<String, Object> withLines(Map<String, Object> data, List<Map<String, Object>> lines) {
        Map<String, Object> m = new LinkedHashMap<>(data);
        m.put("lines", lines);
        return m;
    }

    /** SD-020: sets (reason given) or releases (blank) the rejection or a block of one line of a confirmed order. A rejection cannot be set on a line already delivered. */
    private Doc lineBlock(Doc so, Map<String, Object> params, Principal by) {
        if (!config.bool(com.alphaxine.alphavyne.sd.api.SdW1.CFG_LINE_BLOCKS, so.companyCode())) throw new PlatformException.Invalid("Item-level rejection and blocks are not switched on (" + com.alphaxine.alphavyne.sd.api.SdW1.CFG_LINE_BLOCKS + ").");
        long no = Data.lng(params, "line");
        String what = Data.str(params, "what"), code = Data.str(params, "reasonCode");
        String field = switch (what) { case "REJECTION" -> "rejectionReason"; case "BILLING_BLOCK" -> "lineBillingBlock"; default -> "lineDeliveryBlock"; };
        if (code != null) {
            Doc r = store().find("ref." + SdB2.REASON, code.trim().toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
            if (r == null || !what.equals(Data.str(r.data(), "reasonKind"))) throw new PlatformException.Invalid("Reason code " + code + " is not an active reason of kind " + what + ".");
            code = r.number();
        }
        boolean fxReject = config.bool(SdW3.CFG_FX_REJECT, so.companyCode());
        if (so.data().get("docRate") != null && "REJECTION".equals(what) && !fxReject) throw new PlatformException.Invalid("A line of a foreign-currency order cannot be rejected here.");
        final String reason = code;
        boolean[] found = {false};
        List<Map<String, Object>> lines = Data.lines(so.data());
        for (Map<String, Object> l : lines) if (Data.lng(l, "lineNo") == no) {
            found[0] = true;
            if (reason != null && "REJECTION".equals(what) && Data.lng(l, "deliveredMilli") > 0) throw new PlatformException.Invalid("Line " + no + " is already delivered; it cannot be rejected.");
        }
        if (!found[0]) throw new PlatformException.Invalid("Order " + so.number() + " has no line " + no + ".");
        for (Map<String, Object> l : lines) if (Data.lng(l, "lineNo") == no) { if (reason == null) l.remove(field); else l.put(field, reason); }
        Doc out = so.put("lines", lines);
        if (fxReject && so.data().get("docRate") != null && "REJECTION".equals(what)) {   // SD-020: the open value of a foreign-currency order, in the company currency at the document rate, leaves out the rejected lines
            long v = 0;
            for (Map<String, Object> l : lines) if (Data.str(l, "rejectionReason") == null) v += l.get("netAmount") != null ? Data.lng(l, "netAmount") : Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitPrice"));
            out = out.put("amountLocal", toLocal(so, v)).put("amountAfterRejection", v);
        }
        return out;
    }

    Doc onOrderTransition(Doc so, String action, Map<String, Object> params, Principal by) {
        if ("line_block".equals(action)) { Doc u = lineBlock(so, params, by); audit.record(AuditEvent.of(by.username(), "sd", "ORDER_LINE_BLOCK", "SD_ORDER", so.number()).withDetail(Data.str(params, "what") + " line " + Data.lng(params, "line") + " " + (Data.str(params, "reasonCode") == null ? "released" : Data.str(params, "reasonCode")))); return u; }
        Doc blockResult = b2.transition(so, action, params, by);
        if (blockResult != null && !"cancel".equals(action)) return blockResult;   // the four block actions; cancel continues below with the reason kept
        if (blockResult != null) so = blockResult;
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
            long v = 0;
            for (Map<String, Object> l : Data.lines(o.data())) if (Data.str(l, "rejectionReason") == null) v += SdExactPrice.of(l, Math.max(0, Data.lng(l, "qtyMilli") - Data.lng(l, "billedMilli")));
            total += toLocal(o, v);   // a foreign-currency order counts at its own document rate, in the company currency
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
        SdW3Service.Group g = w3 == null ? null : w3.group(material, company);   // SD-041
        LocalDate today = LocalDate.now(clock);
        if (g != null && "NONE".equals(g.scope())) return new Promise("AVAILABLE", today, needMilli, "no availability check");
        Promise p = promiseChecked(material, plant, needMilli, requested, exceptOrder, company, g, today);
        if (g != null && g.leadDays() > 0 && p.date() != null && !"AVAILABLE".equals(p.status())) {
            LocalDate d = p.date().plusDays(g.leadDays());
            String st = "SCHEDULED".equals(p.status()) || "LATE".equals(p.status()) ? "SCHEDULED" : p.status();
            return new Promise(requested != null && d.isAfter(requested) ? "LATE" : st, d, p.freeNowMilli(), p.source());
        }
        return p;
    }

    private Promise promiseChecked(String material, String plant, long needMilli, LocalDate requested, String exceptOrder, String company, SdW3Service.Group g, LocalDate today) {
        long free = stock.availableToPromise(material, plant) - (g != null && !g.others() ? 0 : committed(plant, material, exceptOrder));
        if (free >= needMilli) return new Promise("AVAILABLE", today, free, null);
        long running = free;
        if (config.bool(SdConfigKeys.ATP_SUPPLY, company) && (g == null || "STOCK_SUPPLY".equals(g.scope()) || "FULL".equals(g.scope()))) {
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
        if (config.bool(SdConfigKeys.ATP_CTP, company) && (g == null || "FULL".equals(g.scope()))) {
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
        // SD-006: with the hierarchy switched on the credit account is the top customer of the hierarchy and its exposure is that of every customer below it
        String account = w1.hierarchyOn(company) ? w1.creditAccount(customer) : customer;
        Doc prof = store().find("ref." + SdDocTypes.CREDIT_PROFILE, account).filter(p -> "ACTIVE".equals(p.status())).orElse(null);
        long ar = 0, open = 0;
        for (String c : w1.hierarchyOn(company) ? w1.members(account) : List.of(customer)) { ar += receivables.openBalanceLocal(company, c); open += openOrderValue(company, c, exceptOrder); }
        return new CreditView(customer, prof == null ? 0 : Data.lng(prof.data(), "limit"), prof == null ? null : Data.str(prof.data(), "mode"), prof != null && Data.bool(prof.data(), "hold"), ar, open, ar + open + extra, prof != null);
    }

    private Doc confirm(Doc so, Principal by) {
        String plant = Data.str(so.data(), "plant"), customer = Data.str(so.data(), "customer");
        boolean blockGlobal = config.bool(SdConfigKeys.ATP_BLOCK, so.companyCode()), blockLate = config.bool(SdConfigKeys.ATP_BLOCK_LATE, so.companyCode());
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(so.data());
        boolean short_ = false;
        String requested = Data.str(so.data(), "requestedDate");
        for (Map<String, Object> l : lines) {
            String mat = Data.str(l, "material");
            long need = Qty.milli(l, "qty");
            if (SdW4Service.nonStock(l)) continue;   // SD-018: a service or licence line has no stock to check
            Promise p = promise(mat, plant, need, requested == null ? null : LocalDate.parse(requested), so.number(), so.companyCode());
            SdW3Service.Group grp = w3 == null ? null : w3.group(mat, so.companyCode());
            boolean block = grp != null && !"INHERIT".equals(grp.block()) ? "YES".equals(grp.block()) : blockGlobal;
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
            CreditView c = credit(so.companyCode(), customer, toLocal(so, so.amount()), so.number());
            exposure = c.exposure(); limit = c.limit();
            if (c.profile()) {
                boolean over = c.hold() || c.exposure() > c.limit();
                status = !over ? "OK" : "BLOCK".equals(c.mode()) || c.hold() ? "BLOCKED" : "WARNING";
                blocked = "BLOCKED".equals(status);
                if (creditRules.enabled(so.companyCode())) {
                    Doc prof = store().find("ref." + SdDocTypes.CREDIT_PROFILE, customer).orElse(null);
                    List<String> why = prof == null ? List.of() : creditRules.reasons(so.companyCode(), customer, prof, c.exposure());
                    if (!why.isEmpty()) { status = "BLOCKED"; blocked = true; over = true; out = out.put("creditReasons", why); audit.record(AuditEvent.of(by.username(), "sd", "CREDIT_CHECK_RISK_CLASS", "SD_ORDER", so.number()).withDetail(String.join(" | ", why))); }
                }
                if (over) audit.record(AuditEvent.of(by.username(), "sd", "CREDIT_CHECK_" + status, "SD_ORDER", so.number()).withDetail("exposure " + c.exposure() + " limit " + c.limit() + (c.hold() ? " (customer on hold)" : "")));
            }
        }
        return out.put("creditStatus", status).put("creditBlocked", blocked).put("creditExposure", exposure).put("creditLimit", limit);
    }

    // ---- progress (called by delivery, billing, return) ------------------------------------------------------------------------------------------

    /** The partner the receivable of a billing document is booked on: the order's payer when {@code sd.partners.bill_to_payer} is on and a payer is named, else the sold-to party. */
    String payerFor(Doc order, String soldTo) {
        if (order == null || !config.bool(com.alphaxine.alphavyne.sd.internal.config.SdA1Config.BILL_TO_PAYER, order.companyCode())) return soldTo;
        String payer = Data.str(order.data(), "payer");
        return payer == null ? soldTo : payer;
    }

    /** Refuses a value increase that would push the customer over a blocking credit limit (only while credit enforcement is on). */
    void recheckCreditOnIncrease(Doc so, long newAmount) {
        if (newAmount <= so.amount() || !config.bool(SdConfigKeys.CREDIT_ENFORCE, so.companyCode())) return;
        CreditView c = credit(so.companyCode(), Data.str(so.data(), "customer"), toLocal(so, newAmount), so.number());
        if (c.profile() && (c.hold() || c.exposure() > c.limit()) && ("BLOCK".equals(c.mode()) || c.hold()))
            throw new PlatformException.Invalid("The change would take the customer's exposure (" + c.exposure() + ") over the credit limit (" + c.limit() + (c.hold() ? ", customer on hold" : "") + "); have the credit released first.");
    }

    /** Row-locks the order, applies {@code change} to its lines, recomputes the status and saves. */
    Doc updateOrder(String number, String actor, UnaryOperator<List<Map<String, Object>>> change) { return updateOrder(number, actor, change, null, null); }

    /** As above; a change document also sets the new order value and extra header data (version, change log). */
    Doc updateOrder(String number, String actor, UnaryOperator<List<Map<String, Object>>> change, Long newAmount, Map<String, Object> extra) {
        Doc so = store().findForUpdate(SdDocTypes.ORDER, number).orElseThrow(() -> new PlatformException.Invalid("Sales order " + number + " does not exist."));
        List<Map<String, Object>> lines = change.apply(Data.lines(so.data()));
        boolean allDelivered = true, allBilled = true, any = false;
        for (Map<String, Object> l : lines) {
            if (Data.str(l, "rejectionReason") != null) continue;   // SD-020: a rejected line is neither delivered nor billed, so it does not keep the order open
            long q = Data.lng(l, "qtyMilli"), dv = Data.lng(l, "deliveredMilli"), b = Data.lng(l, "billedMilli");
            if (dv < q) allDelivered = false;
            if (b < dv || b < q) allBilled = false;
            if (dv > 0) any = true;
        }
        String status = so.status();
        if (List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED", "CLOSED").contains(status)) status = allDelivered && allBilled ? "CLOSED" : allDelivered ? "DELIVERED" : any ? "PARTIALLY_DELIVERED" : "OPEN";
        Map<String, Object> m = new LinkedHashMap<>(so.data());
        m.put("lines", lines);
        if (extra != null) m.putAll(extra);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store().update(new Doc(so.id(), so.kind(), so.number(), so.companyCode(), status, so.partnerId(), so.docDate(), so.currency(), newAmount == null ? so.amount() : newAmount, m, so.createdBy(), so.createdAt(), actor, at, so.version()))) {
            throw new PlatformException.Conflict("Sales order " + number + " was changed concurrently; retry.");
        }
        if (!status.equals(so.status())) audit.record(AuditEvent.of(actor, "sd", "ORDER_STATUS_" + status, "SD_ORDER", number).withDetail("from " + so.status()));
        return store().find(SdDocTypes.ORDER, number).orElseThrow();
    }
}
