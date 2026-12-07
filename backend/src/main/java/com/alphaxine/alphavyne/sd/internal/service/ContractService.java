package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Contracts and framework agreements with call-off tracking (SD-003). A contract fixes the customer, the validity, and either a target quantity per material (QUANTITY) or
 * one target value (VALUE), with optional agreed unit prices. A sales order names the contract it calls off; the order is then checked against the contract (customer,
 * currency, validity, materials, remaining target) and priced at the agreed price. Consumption is never stored: it is worked out from the confirmed call-off orders, so it
 * cannot drift. Overrun is refused (configuration {@code sd.contract.block_overrun}, default on) or only reported.
 */
@Service("sdContractService")   // explicit: src.internal.service.ContractService has the same simple name
public class ContractService {
    public static final String BLOCK_OVERRUN = "sd.contract.block_overrun";
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public ContractService(RecordStores stores, ConfigApi config, Clock clock) {
        this.stores = stores;
        this.config = config;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("sd"); }

    private boolean blockOverrun(String company) { return config.value(BLOCK_OVERRUN, company).map(v -> !Boolean.FALSE.equals(v)).orElse(true); }

    // ---- the contract document ------------------------------------------------------------------------------------------------------------

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        LocalDate from = LocalDate.parse(Data.str(d.data(), "validFrom")), to = LocalDate.parse(Data.str(d.data(), "validTo"));
        if (to.isBefore(from)) errors.add("Valid to is before valid from.");
        String kind = Data.str(d.data(), "kind");
        List<Map<String, Object>> lines = Data.lines(d.data());
        long total = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo");
            if (!seen.add(Data.str(l, "material"))) errors.add("Line " + no + ": material " + Data.str(l, "material") + " appears twice; one line per material.");
            long q = l.get("qty") == null ? 0 : Qty.milli(l, "qty");
            l.put("qtyMilli", q);
            if (l.get("unitPrice") != null && Data.lng(l, "unitPrice") < 0) errors.add("Line " + no + ": the agreed price must not be negative.");
            if ("QUANTITY".equals(kind)) {
                if (q <= 0) errors.add("Line " + no + ": a quantity contract needs a target quantity greater than zero.");
                else total += Qty.value(q, Data.lng(l, "unitPrice"));
            }
        }
        if ("VALUE".equals(kind) && Data.lng(d.data(), "targetValue") <= 0) errors.add("A value contract needs a target value greater than zero.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        if ("QUANTITY".equals(kind)) m.put("targetValue", total);
        return d.withData(m).withAmount("QUANTITY".equals(kind) ? total : Data.lng(d.data(), "targetValue"));
    }

    public Doc onTransition(Doc c, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "cancel": {
                if (!callOffs(c.number(), true).isEmpty()) throw new PlatformException.Invalid("Contract " + c.number() + " already has confirmed call-off orders; close it instead of cancelling it.");
                return c.put("cancelReason", Data.str(params, "reason"));
            }
            case "close": return c.put("closedBy", by.username()).put("closedOn", LocalDate.now(clock).toString());
            default: return c;
        }
    }

    // ---- consumption ---------------------------------------------------------------------------------------------------------------------

    /** Orders that name the contract; {@code confirmedOnly} keeps those that count against the target. */
    List<Doc> callOffs(String contract, boolean confirmedOnly) {
        List<Doc> out = new ArrayList<>();
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).data("contract", contract).limit(100_000))) {
            if (!confirmedOnly || SdExt.CALLED_OFF_STATUSES.contains(o.status())) out.add(o);
        }
        return out;
    }

    /** Target, called off, delivered, billed and remaining per material and in value, with the call-off orders. Orders in draft are listed but not counted. */
    public Map<String, Object> status(String number) {
        Doc c = store().find(SdExt.CONTRACT, number).orElseThrow(() -> new PlatformException.NotFound("Contract " + number + " not found."));
        String kind = Data.str(c.data(), "kind");
        Map<String, long[]> perMaterial = new LinkedHashMap<>();
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(c.data())) {
            String mat = Data.str(l, "material");
            perMaterial.put(mat, new long[4]);
            rows.put(mat, Data.mapOf("material", mat, "uom", Data.str(l, "uom"), "targetMilli", Data.lng(l, "qtyMilli"), "agreedPrice", l.get("unitPrice") == null ? null : Data.lng(l, "unitPrice")));
        }
        long calledValue = 0, deliveredValue = 0, billedValue = 0;
        List<Object> orders = new ArrayList<>();
        for (Doc o : callOffs(number, false)) {
            boolean counts = SdExt.CALLED_OFF_STATUSES.contains(o.status());
            orders.add(Data.mapOf("order", o.number(), "status", o.status(), "amount", o.amount(), "counted", counts));
            if (!counts) continue;
            for (Map<String, Object> l : Data.lines(o.data())) {
                long[] a = perMaterial.get(Data.str(l, "material"));
                if (a == null) continue;
                long price = Data.lng(l, "unitPrice");
                a[0] += Data.lng(l, "qtyMilli"); a[1] += Data.lng(l, "deliveredMilli"); a[2] += Data.lng(l, "billedMilli");
                calledValue += Data.lng(l, "netAmount"); deliveredValue += Qty.value(Data.lng(l, "deliveredMilli"), price); billedValue += Qty.value(Data.lng(l, "billedMilli"), price);
            }
        }
        List<Object> lineRows = new ArrayList<>();
        for (var e : rows.entrySet()) {
            long[] a = perMaterial.get(e.getKey());
            Map<String, Object> r = e.getValue();
            r.put("calledOffMilli", a[0]); r.put("deliveredMilli", a[1]); r.put("billedMilli", a[2]);
            r.put("remainingMilli", "QUANTITY".equals(kind) ? Math.max(0, Data.lng(r, "targetMilli") - a[0]) : null);
            lineRows.add(r);
        }
        long target = Data.lng(c.data(), "targetValue");
        LocalDate today = LocalDate.now(clock);
        boolean expired = today.isAfter(LocalDate.parse(Data.str(c.data(), "validTo")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contract", number); out.put("status", c.status()); out.put("kind", kind); out.put("customer", c.partnerId()); out.put("currency", c.currency());
        out.put("validFrom", Data.str(c.data(), "validFrom")); out.put("validTo", Data.str(c.data(), "validTo")); out.put("expired", expired);
        out.put("targetValue", target); out.put("calledOffValue", calledValue); out.put("deliveredValue", deliveredValue); out.put("billedValue", billedValue);
        out.put("remainingValue", Math.max(0, target - calledValue)); out.put("utilisationBp", target <= 0 ? 0 : calledValue * 10_000 / target);
        out.put("lines", lineRows); out.put("orders", orders);
        return out;
    }

    // ---- call-off: validation and pricing of an order -------------------------------------------------------------------------------------

    private Doc activeContract(Doc order, LocalDate date, List<String> errors) {
        String number = Data.str(order.data(), "contract");
        Doc c = store().find(SdExt.CONTRACT, number).orElse(null);
        if (c == null) { errors.add("Contract " + number + " does not exist."); return null; }
        if (!"ACTIVE".equals(c.status())) errors.add("Contract " + number + " is " + c.status() + "; only an active contract can be called off.");
        if (!c.partnerId().equals(Data.str(order.data(), "customer"))) errors.add("Contract " + number + " belongs to customer " + c.partnerId() + ", not " + Data.str(order.data(), "customer") + ".");
        if (!c.currency().equals(order.currency())) errors.add("Contract " + number + " is in " + c.currency() + ", the order in " + order.currency() + ".");
        if (!c.companyCode().equals(order.companyCode())) errors.add("Contract " + number + " belongs to company code " + c.companyCode() + ".");
        if (date.isBefore(LocalDate.parse(Data.str(c.data(), "validFrom"))) || date.isAfter(LocalDate.parse(Data.str(c.data(), "validTo")))) errors.add("The order date " + date + " is outside the validity of contract " + number + " (" + Data.str(c.data(), "validFrom") + " to " + Data.str(c.data(), "validTo") + ").");
        return c;
    }

    /**
     * Prices the order lines that the contract prices (agreed price, no typed price), removing them from {@code rest} so the pricing conditions handle the others; checks
     * that every material is on the contract. Returns the value of the lines it priced. Overrun is checked by {@link #checkOverrun}.
     */
    public long priceCallOff(Doc order, List<Map<String, Object>> lines, List<Map<String, Object>> rest, LocalDate date, List<String> errors) {
        Doc c = activeContract(order, date, errors);
        if (c == null) return 0;
        Map<String, Map<String, Object>> byMat = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(c.data())) byMat.put(Data.str(l, "material"), l);
        long total = 0;
        for (Map<String, Object> l : lines) {
            Map<String, Object> cl = byMat.get(Data.str(l, "material"));
            long no = Data.lng(l, "lineNo");
            if (cl == null) { errors.add("Line " + no + ": material " + Data.str(l, "material") + " is not on contract " + c.number() + "."); continue; }
            if (!Data.str(cl, "uom").equals(Data.str(l, "uom"))) errors.add("Line " + no + ": the contract is in unit " + Data.str(cl, "uom") + ", the line in " + Data.str(l, "uom") + ".");
            if (l.get("unitPrice") == null && cl.get("unitPrice") != null) {
                long q = Qty.milli(l, "qty"), price = Data.lng(cl, "unitPrice");
                if (q <= 0) continue; // the ordinary pricing reports the quantity
                l.put("unitPrice", price); l.put("listUnitPrice", price); l.put("pricing", new ArrayList<Object>(List.of(Data.mapOf("step", "CONTRACT_PRICE", "condition", c.number(), "unitPrice", price))));
                long v = Qty.value(q, price);
                l.put("netAmount", v); l.put("qtyMilli", q);
                total += v;
                rest.remove(l);
            }
        }
        return total;
    }

    /** The order's quantities and value against what is left on its contract (other confirmed call-offs excluded from this order). Throws unless overrun is only reported. */
    public List<String> checkOverrun(Doc order) {
        String number = Data.str(order.data(), "contract");
        List<String> problems = new ArrayList<>();
        if (number == null) return problems;
        Doc c = store().find(SdExt.CONTRACT, number).orElse(null);
        if (c == null) return problems;
        String kind = Data.str(c.data(), "kind");
        Map<String, Long> target = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(c.data())) target.put(Data.str(l, "material"), Data.lng(l, "qtyMilli"));
        Map<String, Long> used = new LinkedHashMap<>();
        long usedValue = 0;
        for (Doc o : callOffs(number, true)) {
            if (o.number().equals(order.number())) continue;
            for (Map<String, Object> l : Data.lines(o.data())) { used.merge(Data.str(l, "material"), Data.lng(l, "qtyMilli"), Long::sum); usedValue += Data.lng(l, "netAmount"); }
        }
        Map<String, Long> mine = new LinkedHashMap<>();
        long myValue = 0;
        for (Map<String, Object> l : Data.lines(order.data())) { mine.merge(Data.str(l, "material"), Qty.milli(l, "qty"), Long::sum); myValue += Data.lng(l, "netAmount"); }
        if ("QUANTITY".equals(kind)) {
            for (var e : mine.entrySet()) {
                Long t = target.get(e.getKey());
                if (t == null) continue;
                long left = t - used.getOrDefault(e.getKey(), 0L);
                if (e.getValue() > left) problems.add("Material " + e.getKey() + ": " + Qty.text(e.getValue()) + " called off but only " + Qty.text(Math.max(0, left)) + " is left on contract " + number + ".");
            }
        } else {
            long left = Data.lng(c.data(), "targetValue") - usedValue;
            if (myValue > left) problems.add("The order value " + myValue + " exceeds the " + Math.max(0, left) + " left on contract " + number + ".");
        }
        return problems;
    }

    /** Refuses (or, when configuration says so, only lets the caller report) an overrun. */
    public void enforceOverrun(Doc order) {
        List<String> p = checkOverrun(order);
        if (!p.isEmpty() && blockOverrun(order.companyCode())) throw new PlatformException.Invalid(p);
    }
}
