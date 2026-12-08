package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.src.api.ContractPricing;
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

/** Purchase requisition and order rules: validation, pricing from contracts and the order's receipt / invoice progress (the DocEngine hooks call these). */
@Service
public class PurchaseRules {
    private final RecordStores stores;
    private final OrgDirectory org;
    private final ContractPricing contracts;
    private final AuditLog audit;
    private final Clock clock;
    private final ContractConsumption consumption;
    private final ServiceAccrual accrual;

    public PurchaseRules(RecordStores stores, OrgDirectory org, ContractPricing contracts, AuditLog audit, Clock clock) {
        this(stores, org, contracts, audit, clock, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PurchaseRules(RecordStores stores, OrgDirectory org, ContractPricing contracts, AuditLog audit, Clock clock, ServiceAccrual accrual) {
        this.accrual = accrual;
        this.stores = stores;
        this.org = org;
        this.contracts = contracts;
        this.audit = audit;
        this.clock = clock;
        this.consumption = new ContractConsumption(stores, contracts, clock);
    }

    RecordStore store() { return stores.of("mm"); }

    // ---- requisition ---------------------------------------------------------------------------------------------------------------

    Doc beforeSavePr(Doc d) {
        long total = 0;
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (Qty.milli(l, "qty") <= 0) errors.add("Line " + Data.lng(l, "lineNo") + ": quantity must be greater than zero.");
            long value = l.get("estimatedPrice") == null ? 0 : Qty.value(Qty.milli(l, "qty"), Data.lng(l, "estimatedPrice"));
            l.put("estimatedValue", value);
            total += value;
            lines.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        return d.withData(m).withAmount(total);
    }

    // ---- order -----------------------------------------------------------------------------------------------------------------------

    Doc beforeSavePo(Doc d) {
        List<String> errors = new ArrayList<>();
        String local = org.companyCurrency(d.companyCode()).orElse(null);
        if (local != null && !local.equals(d.currency())) errors.add("Purchase orders are placed in the company currency (" + local + "); foreign-currency orders are not supported yet (stock is valued in the company currency).");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        String vendor = Data.str(d.data(), "vendor");
        long total = 0;
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "lineNo");
            long qty = Qty.milli(l, "qty"), price = Data.lng(l, "unitPrice");
            if (qty <= 0) errors.add("Line " + no + ": quantity must be greater than zero.");
            if (price <= 0) errors.add("Line " + no + ": unit price must be greater than zero.");
            String contract = Data.str(l, "contract");
            if (contract != null) {
                try {
                    long agreed = contracts.priceFor(contract, vendor, Data.str(l, "material"), date);
                    if (agreed != price) errors.add("Line " + no + ": the price of contract " + contract + " is " + agreed + ", not " + price + ".");
                } catch (PlatformException.Invalid e) { errors.addAll(e.errors().stream().map(x -> "Line " + no + ": " + x).toList()); }
            }
            long net = Qty.value(qty, price);
            l.put("netAmount", net); l.put("qtyMilli", qty); l.put("receivedMilli", 0L); l.put("invoicedMilli", 0L);
            total += net;
            lines.add(l);
        }
        // the maximum quantity of a contract line (MM-004): other orders (not cancelled) plus this one must stay within it
        Map<String, Map<String, Long>> perContract = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) if (Data.str(l, "contract") != null) perContract.computeIfAbsent(Data.str(l, "contract"), k -> new LinkedHashMap<>()).merge(Data.str(l, "material"), Data.lng(l, "qtyMilli"), Long::sum);
        for (var e : perContract.entrySet()) {
            var c = contracts.contract(e.getKey());
            if (c.isPresent()) errors.addAll(consumption.overrun(c.get(), e.getValue(), consumption.ordered(e.getKey(), d.number()), java.util.Map.of()));
        }
        if (accrual != null) errors.addAll(accrual.validate(d.companyCode(), lines));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        return d.withData(m).withAmount(total);
    }

    Doc onPoTransition(Doc po, String action) {
        if ("cancel".equals(action)) {
            for (Map<String, Object> l : Data.lines(po.data())) if (Data.lng(l, "receivedMilli") > 0) throw new PlatformException.Invalid("Goods were already received against line " + Data.lng(l, "lineNo") + "; the order cannot be cancelled (reverse the receipt first).");
        }
        return po;
    }

    // ---- order progress (called by goods receipt and invoice verification) ---------------------------------------------------------------------

    /** Row-locks the order, applies {@code change} to it, recomputes the status and saves. Receipt and invoice quantities live on the order lines. */
    Doc updateOrder(String number, String actor, UnaryOperator<List<Map<String, Object>>> change) {
        Doc po = store().findForUpdate(MmDocTypes.PO, number).orElseThrow(() -> new PlatformException.Invalid("Purchase order " + number + " does not exist."));
        List<Map<String, Object>> lines = change.apply(Data.lines(po.data()));
        boolean allReceived = true, allInvoiced = true, anyReceived = false;
        for (Map<String, Object> l : lines) {
            long q = Data.lng(l, "qtyMilli"), r = Data.lng(l, "receivedMilli"), i = Data.lng(l, "invoicedMilli");
            if (r < q) allReceived = false;
            if (i < r || i < q) allInvoiced = false;
            if (r > 0) anyReceived = true;
        }
        String status = po.status();
        if (!status.equals("DRAFT") && !status.equals("CANCELLED") && !status.equals("IN_APPROVAL")) status = allReceived && allInvoiced ? "CLOSED" : allReceived ? "RECEIVED" : anyReceived ? "PARTIALLY_RECEIVED" : "RELEASED";
        Map<String, Object> m = new LinkedHashMap<>(po.data());
        m.put("lines", lines);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store().update(new Doc(po.id(), po.kind(), po.number(), po.companyCode(), status, po.partnerId(), po.docDate(), po.currency(), po.amount(), m, po.createdBy(), po.createdAt(), actor, at, po.version()))) {
            throw new PlatformException.Conflict("Purchase order " + number + " was changed concurrently; retry.");
        }
        if (!status.equals(po.status())) audit.record(AuditEvent.of(actor, "mm", "PO_STATUS_" + status, "MM_PO", number).withDetail("from " + po.status()));
        return store().find(MmDocTypes.PO, number).orElseThrow();
    }

}
