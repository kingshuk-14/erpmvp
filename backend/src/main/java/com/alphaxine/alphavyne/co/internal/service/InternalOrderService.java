package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.config.CoModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Internal orders (CO-002): cost collectors for capex projects, R&D and campaigns. Costs are posted as cost-centre actuals tagged with the order on the order's cost centre; the order must be
 * released and the collected cost may not pass the budget (config co.order.block_overrun). Settlement moves what is unsettled to the receiver cost centre in Controlling. For capex with an asset
 * receiver the settlement only credits the order and records the asset: capitalisation to a fixed asset is a ledger posting that needs accounting sign-off (approval A-200) and is not made.
 */
@Service
public class InternalOrderService {
    private final RecordStores stores;
    private final CostingService costing;
    private final OrgDirectory org;
    private final ConfigApi config;

    public InternalOrderService(RecordStores stores, CostingService costing, OrgDirectory org, ConfigApi config) { this.stores = stores; this.costing = costing; this.org = org; this.config = config; }

    private RecordStore store() { return stores.of("co"); }

    public Doc orderBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist.");
        String rc = Data.str(d.data(), "receiverCostCentre");
        if (rc != null && !org.costCentreExists(rc)) errors.add("Receiver cost centre " + rc + " does not exist.");
        if (Data.lng(d.data(), "budget") <= 0) errors.add("The budget must be greater than zero.");
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(true)) errors.add("Internal orders are in the company currency.");
        String type = Data.str(d.data(), "orderType"), asset = Data.str(d.data(), "receiverAsset");
        if (asset != null && !"CAPEX".equals(type)) errors.add("Only a capex order settles to an asset under construction.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc orderTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "release" -> release(d);
            case "settle" -> settle(d, Data.str(params, "postingDate"), by.username());
            case "close" -> close(d);
            default -> d;
        };
    }

    private Doc release(Doc d) {
        if (Data.str(d.data(), "receiverCostCentre") == null && Data.str(d.data(), "receiverAsset") == null) throw new PlatformException.Invalid("Name the settlement receiver (a cost centre, or an asset for capex) before releasing the order.");
        return d;
    }

    /** All postings of the order (not reversed), as documents. */
    List<Doc> postings(String order) {
        List<Doc> out = new ArrayList<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).status("POSTED").data("internalOrder", order).limit(100_000))) out.add(a);
        return out;
    }

    /** Gross cost collected (postings other than settlements) and what is still unsettled. */
    public Map<String, Object> position(Doc order) {
        long gross = 0, balance = 0;
        for (Doc a : postings(order.number())) {
            balance += a.amount();
            if (!"settlement".equals(Data.str(a.data(), "source"))) gross += a.amount();
        }
        long budget = Data.lng(order.data(), "budget");
        return Data.mapOf("order", order.number(), "budget", budget, "collected", gross, "remainingBudget", budget - gross, "unsettled", balance, "settled", gross - balance);
    }

    /** Called before a cost-centre actual that names an internal order is created. */
    public void checkActual(Doc a) {
        String no = Data.str(a.data(), "internalOrder");
        if (no == null) return;
        Doc o = store().find(CoDocTypes.INTORDER, no).orElseThrow(() -> new PlatformException.Invalid("Internal order " + no + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!"RELEASED".equals(o.status())) errors.add("Internal order " + no + " is " + o.status() + "; costs can only be collected on a released order.");
        if (!o.companyCode().equals(a.companyCode())) errors.add("The company code must match the order (" + o.companyCode() + ").");
        if (!Data.str(o.data(), "costCentre").equals(Data.str(a.data(), "costCentre"))) errors.add("Costs of order " + no + " are booked on its cost centre " + Data.str(o.data(), "costCentre") + ".");
        long amount = Data.lng(a.data(), "amount");
        if (amount > 0 && config.bool(CoModuleConfig.Keys.BLOCK_ORDER_OVERRUN, null)) {
            long collected = ((Number) position(o).get("collected")).longValue();
            if (collected + amount > Data.lng(o.data(), "budget")) errors.add("Order " + no + ": " + (collected + amount) + " would pass the budget of " + Data.lng(o.data(), "budget") + " (minor units); raise the budget on a new order or switch the check off in the configuration.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    private Doc settle(Doc o, String dateText, String actor) {
        LocalDate date;
        try { date = LocalDate.parse(dateText); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("The settlement date looks like 2026-11-30."); }
        long unsettled = ((Number) position(o).get("unsettled")).longValue();
        if (unsettled == 0) throw new PlatformException.Invalid("Order " + o.number() + " has nothing to settle.");
        String cc = Data.str(o.data(), "costCentre"), rc = Data.str(o.data(), "receiverCostCentre"), asset = Data.str(o.data(), "receiverAsset");
        Map<String, Object> tag = new LinkedHashMap<>(Data.mapOf("internalOrder", o.number()));
        costing.postTagged(cc, o.companyCode(), date, "ORDER_SETTLEMENT", -unsettled, o.currency(), "settlement", "Settlement of " + o.number(), actor, tag);
        String mode;
        if (rc != null) {
            costing.postTagged(rc, o.companyCode(), date, "ORDER_SETTLEMENT", unsettled, o.currency(), "settlement-in", "Settled from " + o.number(), actor, Data.mapOf("settledFromOrder", o.number()));
            mode = "COST_CENTRE";
        } else mode = "ASSET_PENDING_CAPITALISATION";
        Map<String, Object> m = new LinkedHashMap<>(o.data());
        List<Object> hist = new ArrayList<>(m.get("settlements") instanceof List<?> l ? l : List.of());
        hist.add(Data.mapOf("date", date.toString(), "amount", unsettled, "mode", mode, "receiver", rc != null ? rc : asset, "by", actor));
        m.put("settlements", hist);
        return o.withData(m);
    }

    private Doc close(Doc o) {
        long unsettled = ((Number) position(o).get("unsettled")).longValue();
        if (unsettled != 0) throw new PlatformException.Invalid("Order " + o.number() + " still has " + unsettled + " (minor units) unsettled; settle it before closing.");
        return o;
    }
}
