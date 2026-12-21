package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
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

    private OrderLedgerBridge ledger;

    public InternalOrderService(RecordStores stores, CostingService costing, OrgDirectory org, ConfigApi config) { this.stores = stores; this.costing = costing; this.org = org; this.config = config; }

    @org.springframework.beans.factory.annotation.Autowired
    public InternalOrderService(RecordStores stores, CostingService costing, OrgDirectory org, ConfigApi config, OrderLedgerBridge ledger) { this(stores, costing, org, config); this.ledger = ledger; }

    /** CO-027: attaches the bridge to the ledger and to fixed assets (an environment that builds the service by hand). */
    public InternalOrderService useLedger(OrderLedgerBridge b) { this.ledger = b; return this; }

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
        String tc = Data.str(d.data(), "orderTypeCode");
        if (config.bool(CoA1.CFG_ORDER_TYPES, "*") && tc == null) errors.add("Name the order type (co.order.enforce_types is on).");
        if (tc != null) {
            Doc t = store().find("ref." + CoA1.ORDER_TYPE, tc.trim().toUpperCase()).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
            if (t == null) errors.add("Order type " + tc + " is not defined or is inactive.");
            else if (!Data.str(t.data(), "baseType").equals(type)) errors.add("Order type " + tc + " behaves like " + Data.str(t.data(), "baseType") + ", the order is " + type + ".");
        }
        String parent = Data.str(d.data(), "parentOrder");
        if (parent != null) {
            if (parent.equals(d.number())) errors.add("An order cannot be its own parent.");
            else {
                Doc p = store().find(CoDocTypes.INTORDER, parent).orElse(null);
                if (p == null) errors.add("Parent order " + parent + " does not exist.");
                else if (!p.companyCode().equals(d.companyCode())) errors.add("The parent order belongs to another company code.");
                else {
                    int hops = 0;
                    for (Doc x = p; x != null && Data.str(x.data(), "parentOrder") != null && hops < 50; hops++) {
                        if (Data.str(x.data(), "parentOrder").equals(d.number())) { errors.add("The parent chain leads back to this order."); break; }
                        x = store().find(CoDocTypes.INTORDER, Data.str(x.data(), "parentOrder")).orElse(null);
                    }
                }
            }
        }
        String vt = Data.str(d.data(), "validTo");
        if (vt != null) {
            try { if (LocalDate.parse(vt).isBefore(LocalDate.parse(Data.str(d.data(), "validFrom")))) errors.add("Valid to is before valid from."); }
            catch (DateTimeParseException e) { errors.add("Valid to must be a date (YYYY-MM-DD)."); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc orderTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "release" -> release(d);
            case "settle" -> settle(d, Data.str(params, "postingDate"), by.username(), params.get("amount") == null ? null : Data.lng(params, "amount"));
            case "close" -> close(d);
            default -> d;
        };
    }

    private Doc release(Doc d) {
        if (Data.str(d.data(), "receiverCostCentre") == null && Data.str(d.data(), "receiverAsset") == null && !(config.bool(com.alphaxine.alphavyne.co.api.CoW2.CFG_SETTLEMENT_RULES, "*") && !rules(d.number()).isEmpty())) throw new PlatformException.Invalid("Name the settlement receiver (a cost centre, or an asset for capex) before releasing the order.");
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
        if (Data.str(o.data(), "validTo") != null && a.docDate() != null && a.docDate().isAfter(LocalDate.parse(Data.str(o.data(), "validTo")))) errors.add("Order " + no + " is valid to " + Data.str(o.data(), "validTo") + "; no cost is collected after it.");
        if (!o.companyCode().equals(a.companyCode())) errors.add("The company code must match the order (" + o.companyCode() + ").");
        if (!Data.str(o.data(), "costCentre").equals(Data.str(a.data(), "costCentre"))) errors.add("Costs of order " + no + " are booked on its cost centre " + Data.str(o.data(), "costCentre") + ".");
        long amount = Data.lng(a.data(), "amount");
        if (amount > 0 && config.bool(CoModuleConfig.Keys.BLOCK_ORDER_OVERRUN, null)) {
            long collected = ((Number) position(o).get("collected")).longValue();
            if (collected + amount > Data.lng(o.data(), "budget")) errors.add("Order " + no + ": " + (collected + amount) + " would pass the budget of " + Data.lng(o.data(), "budget") + " (minor units); raise the budget on a new order or switch the check off in the configuration.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    private record Rule(String type, String receiver, long shareBp) {}

    /** CO-026: the active settlement rules of an order, in code order. */
    List<Rule> rules(String order) {
        List<Doc> docs = new ArrayList<>(store().list(RecordStore.Query.of("ref." + com.alphaxine.alphavyne.co.api.CoW2.SETTLEMENT_RULE).status("ACTIVE").limit(5000)));
        docs.sort(java.util.Comparator.comparing(Doc::number));
        List<Rule> out = new ArrayList<>();
        for (Doc r : docs) if (order.equals(Data.str(r.data(), "order"))) out.add(new Rule(Data.str(r.data(), "receiverType"), Data.str(r.data(), "receiver"), Data.lng(r.data(), "shareBp")));
        return out;
    }

    /** Settlement by rules: the amount (all unsettled, or the part asked for) is split by share; the rounding rest goes to the last receiver. */
    private Doc settleByRules(Doc o, LocalDate date, String actor, Long part) {
        List<Rule> rules = rules(o.number());
        long total = rules.stream().mapToLong(Rule::shareBp).sum();
        if (total != 10_000) throw new PlatformException.Invalid("The settlement rules of " + o.number() + " total " + total + " basis points; they must total 10000.");
        long unsettled = ((Number) position(o).get("unsettled")).longValue();
        if (unsettled <= 0) throw new PlatformException.Invalid("Order " + o.number() + " has nothing to settle.");
        long amount = part == null ? unsettled : part;
        if (amount <= 0 || amount > unsettled) throw new PlatformException.Invalid("The amount to settle must be between 1 and the unsettled " + unsettled + " (minor units).");
        String cc = Data.str(o.data(), "costCentre");
        List<Object> hist = new ArrayList<>();
        long[] shares = new long[rules.size()];
        long given = 0;
        for (int i = 0; i < rules.size(); i++) { shares[i] = i == rules.size() - 1 ? amount - given : Math.floorDiv(amount * rules.get(i).shareBp(), 10_000L); given += shares[i]; }
        int seq = Data.lng(o.data(), "settleSeq") > 0 ? (int) Data.lng(o.data(), "settleSeq") : 0;
        // CO-027: ledger and asset receivers are checked before anything is posted (no half settlement)
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            if (shares[i] == 0 || !("GL".equals(r.type()) || "ASSET".equals(r.type()))) continue;
            if (ledger == null) throw new PlatformException.Conflict("Settlement to " + r.type() + " needs the ledger bridge; nothing was posted.");
            ledger.preflight(o, r.type(), r.receiver(), shares[i], o.currency(), date, o.number() + "-" + (seq + 1) + "-" + (i + 1), actor);
        }
        seq++;
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            long share = shares[i];
            if (share == 0) continue;
            if ("GL".equals(r.type()) || "ASSET".equals(r.type())) {
                String ref = ledger.settle(o, r.type(), r.receiver(), share, o.currency(), date, o.number() + "-" + seq + "-" + (i + 1), actor);
                hist.add(Data.mapOf("date", date.toString(), "amount", share, "mode", r.type(), "receiver", r.receiver(), "document", ref, "by", actor));
                continue;
            }
            String rcc = r.receiver(); Map<String, Object> inTag = new LinkedHashMap<>(Data.mapOf("settledFromOrder", o.number()));
            if ("ORDER".equals(r.type())) {
                Doc ro = store().find(CoDocTypes.INTORDER, r.receiver()).orElseThrow(() -> new PlatformException.Invalid("Receiver order " + r.receiver() + " does not exist."));
                if (!"RELEASED".equals(ro.status()) || !ro.companyCode().equals(o.companyCode())) throw new PlatformException.Invalid("Receiver order " + r.receiver() + " must be released and in company " + o.companyCode() + ".");
                rcc = Data.str(ro.data(), "costCentre"); inTag.put("internalOrder", ro.number());
            } else if (!org.costCentreExists(rcc)) throw new PlatformException.Invalid("Receiver cost centre " + rcc + " does not exist.");
            costing.postTagged(rcc, o.companyCode(), date, "ORDER_SETTLEMENT", share, o.currency(), "settlement-in", "Settled from " + o.number(), actor, inTag);
            hist.add(Data.mapOf("date", date.toString(), "amount", share, "mode", r.type(), "receiver", r.receiver(), "by", actor));
        }
        costing.postTagged(cc, o.companyCode(), date, "ORDER_SETTLEMENT", -amount, o.currency(), "settlement", "Settlement of " + o.number(), actor, new LinkedHashMap<>(Data.mapOf("internalOrder", o.number())));
        Map<String, Object> m = new LinkedHashMap<>(o.data());
        List<Object> all = new ArrayList<>(m.get("settlements") instanceof List<?> l ? l : List.of());
        all.addAll(hist);
        m.put("settlements", all); m.put("settleSeq", (long) seq);
        return o.withData(m);
    }

    private Doc settle(Doc o, String dateText, String actor, Long part) {
        LocalDate date;
        try { date = LocalDate.parse(dateText); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("The settlement date looks like 2026-11-30."); }
        boolean byRules = config.bool(com.alphaxine.alphavyne.co.api.CoW2.CFG_SETTLEMENT_RULES, "*");
        if (byRules && !rules(o.number()).isEmpty()) return settleByRules(o, date, actor, part);
        if (part != null) throw new PlatformException.Invalid("A part settlement needs co.order.settlement_rules on and settlement rules for the order.");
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
