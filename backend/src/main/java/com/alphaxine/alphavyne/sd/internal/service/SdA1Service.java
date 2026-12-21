package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.api.SdApprovalTrigger;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Wave A1 rules of Sales: partner functions (SD-005), approval triggers (SD-030) and change documents for confirmed orders (SD-016). The change document works like the purchase order change of Materials:
 * it is validated against the order as it is, a value change above the limit goes through the approval chain, and applying it writes a new order version with a change log. Delivered and billed quantities are never
 * reduced, a billed line keeps its price, and a value increase is re-checked against a blocking credit limit.
 */
@Service
public class SdA1Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MasterDataDirectory md;
    private final AuditLog audit;
    private final Clock clock;
    private final SalesOrderService orders;
    private final List<SdApprovalTrigger> triggers;

    public SdA1Service(RecordStores stores, ConfigApi config, MasterDataDirectory md, AuditLog audit, Clock clock, SalesOrderService orders, List<SdApprovalTrigger> triggers) {
        this.stores = stores; this.config = config; this.md = md; this.audit = audit; this.clock = clock; this.orders = orders; this.triggers = triggers;
    }

    // ---- partner functions ------------------------------------------------------------------------------------------------------------------

    public Doc partners(Doc d, Principal by, boolean creating) {
        Doc out = d;
        if (creating && config.bool(SdA1Config.PARTNER_DETERMINATION, d.companyCode())) {
            Doc rule = stores.of("sd").find("ref." + SdA1Types.PARTNER_FUNCTIONS, Data.str(d.data(), "customer")).filter(r -> "ACTIVE".equals(r.status())).orElse(null);
            if (rule != null) for (String k : List.of("shipTo", "billTo", "payer", "salesEmployee")) if (Data.str(out.data(), k) == null && Data.str(rule.data(), k) != null) out = out.put(k, Data.str(rule.data(), k));
            if (Data.str(out.data(), "salesEmployee") == null) out = out.put("salesEmployee", by.username());
        }
        List<String> errs = new ArrayList<>();
        for (String k : List.of("shipTo", "billTo", "payer")) {
            String p = Data.str(out.data(), k);
            if (p != null && !md.businessPartnerHasRole(p, "CUSTOMER")) errs.add(k + ": business partner " + p + " is not a customer.");
        }
        if (!errs.isEmpty()) throw new PlatformException.Invalid(errs);
        return out;
    }

    // ---- approval ---------------------------------------------------------------------------------------------------------------------------

    public List<String> approvalReasons(String kind, String action, Doc d) {
        if (!config.bool(SdA1Config.APPROVAL_ENABLED, d.companyCode())) return List.of();
        List<String> out = new ArrayList<>();
        for (SdApprovalTrigger t : triggers) out.addAll(t.reasons(kind, action, d));
        return out;
    }

    public boolean needsApproval(String kind, String action, Doc d) {
        boolean relevant = "ORDER".equals(kind) ? "confirm".equals(action) : "send".equals(action);
        return relevant && !approvalReasons(kind, action, d).isEmpty();
    }

    // ---- order changes ----------------------------------------------------------------------------------------------------------------------

    private record Plan(List<Map<String, Object>> lines, long oldTotal, long newTotal, List<Map<String, Object>> changes) {}

    private Plan plan(Doc so, Doc change) {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(so.data())) lines.add(new LinkedHashMap<>(l));
        List<Map<String, Object>> changes = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        long oldTotal = so.amount(), newTotal = 0;
        List<Map<String, Object>> added = new ArrayList<>();
        for (Map<String, Object> c : Data.lines(change.data())) {
            long no = Data.bool(c, "newLine") ? 0 : Data.lng(c, "lineNo");
            if (no == 0) {   // wave B1: a line marked as new
                if (!config.bool(com.alphaxine.alphavyne.sd.api.SdB1.CFG_AMEND_ADD_LINES, so.companyCode())) { errors.add("Adding a line to a confirmed order is switched off (configuration " + com.alphaxine.alphavyne.sd.api.SdB1.CFG_AMEND_ADD_LINES + ")."); continue; }
                if (Data.str(c, "material") == null || Data.str(c, "uom") == null || c.get("qty") == null || Qty.milli(c.get("qty")) <= 0) { errors.add("A new line needs a material, a unit and a positive quantity."); continue; }
                if (Data.str(c, "rejectReason") != null) { errors.add("A new line cannot be rejected."); continue; }
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("material", Data.str(c, "material")); n.put("uom", Data.str(c, "uom")); n.put("qty", c.get("qty"));
                if (c.get("unitPrice") != null && !c.get("unitPrice").toString().isBlank()) n.put("unitPrice", Data.lng(c, "unitPrice"));
                added.add(n);
                continue;
            }
            Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == no).findFirst().orElse(null);
            if (l == null) { errors.add("The order has no line " + no + "."); continue; }
            long done = Math.max(Data.lng(l, "deliveredMilli"), Data.lng(l, "billedMilli"));
            String rej = Data.str(c, "rejectReason");
            if (rej != null) {
                if (Data.lng(l, "qtyMilli") == done) { errors.add("Line " + no + " has no open quantity to reject."); continue; }
                changes.add(Data.mapOf("lineNo", no, "field", "rejected", "from", Data.lng(l, "qtyMilli"), "to", done, "reason", rej));
                l.put("qtyMilli", done); l.put("qty", Qty.of(done)); l.put("rejectReason", rej);
                continue;
            }
            if (c.get("qty") != null && !c.get("qty").toString().isBlank()) {
                long q = Qty.milli(c.get("qty"));
                if (q <= 0) errors.add("Line " + no + ": the quantity must be positive (to drop the open quantity, reject the line with a reason).");
                else if (q < done) errors.add("Line " + no + ": " + Qty.text(done) + " were already delivered or billed; the quantity cannot go below that.");
                else if (q != Data.lng(l, "qtyMilli")) { changes.add(Data.mapOf("lineNo", no, "field", "qty", "from", Data.lng(l, "qtyMilli"), "to", q)); l.put("qtyMilli", q); l.put("qty", Qty.of(q)); }
            }
            if (c.get("unitPrice") != null && !c.get("unitPrice").toString().isBlank()) {
                long pr = Data.lng(c, "unitPrice");
                if (pr < 0) errors.add("Line " + no + ": the price must not be negative.");
                else if (pr != Data.lng(l, "unitPrice")) {
                    if (Data.lng(l, "billedMilli") > 0) errors.add("Line " + no + ": already billed; its price can no longer be changed.");
                    else { changes.add(Data.mapOf("lineNo", no, "field", "unitPrice", "from", Data.lng(l, "unitPrice"), "to", pr)); l.put("unitPrice", pr); }
                }
            }
        }
        if (!added.isEmpty() && errors.isEmpty()) {
            long next = lines.stream().mapToLong(x -> Data.lng(x, "lineNo")).max().orElse(0) + 1;
            for (Map<String, Object> n : added) n.put("lineNo", next++);
            orders.priceAddedLines(so, added, errors);
            if (errors.isEmpty()) for (Map<String, Object> n : added) {
                n.put("deliveredMilli", 0L); n.put("billedMilli", 0L); n.put("returnedMilli", 0L);
                lines.add(n);
                changes.add(Data.mapOf("lineNo", Data.lng(n, "lineNo"), "field", "added", "from", 0L, "to", Data.lng(n, "qtyMilli"), "material", Data.str(n, "material"), "unitPrice", Data.lng(n, "unitPrice")));
            }
        }
        if (changes.isEmpty() && errors.isEmpty()) errors.add("The change document changes nothing.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        for (Map<String, Object> l : lines) { long net = Qty.value(Data.lng(l, "qtyMilli"), Data.lng(l, "unitPrice")); l.put("netAmount", net); newTotal += net; }
        return new Plan(lines, oldTotal, newTotal, changes);
    }

    private Doc openOrder(String number, boolean lock) {
        Doc so = (lock ? stores.of("sd").findForUpdate(SdDocTypes.ORDER, number) : stores.of("sd").find(SdDocTypes.ORDER, number)).orElseThrow(() -> new PlatformException.Invalid("Sales order " + number + " does not exist."));
        if (!List.of("OPEN", "PARTIALLY_DELIVERED").contains(so.status())) throw new PlatformException.Invalid("Only a confirmed order that is not yet complete can be changed this way; " + number + " is " + so.status() + (so.status().equals("DRAFT") ? " (edit it directly)." : "."));
        if (Data.bool(so.data(), "creditBlocked")) throw new PlatformException.Invalid("Order " + number + " is blocked for credit; release the block before changing it.");
        return so;
    }

    public Doc changeBeforeSave(Doc d) {
        if (!config.bool(SdA1Config.AMEND_ENABLED, null)) throw new PlatformException.Invalid("Changing confirmed sales orders is switched off (configuration " + SdA1Config.AMEND_ENABLED + ").");
        Doc so = openOrder(Data.str(d.data(), "order"), false);
        Plan p = plan(so, d);
        Doc x = d.put("oldTotal", p.oldTotal()).put("newTotal", p.newTotal()).put("valueDelta", p.newTotal() - p.oldTotal()).withCurrency(so.currency()).withAmount(Math.abs(p.newTotal() - p.oldTotal()));
        return new Doc(x.id(), x.kind(), x.number(), so.companyCode(), x.status(), so.partnerId(), x.docDate(), x.currency(), x.amount(), x.data(), x.createdBy(), x.createdAt(), x.updatedBy(), x.updatedAt(), x.version());
    }

    public boolean changeNeedsApproval(Doc d, String action) {
        if (!"apply".equals(action)) return false;
        long old = Data.lng(d.data(), "oldTotal"), delta = Math.abs(Data.lng(d.data(), "valueDelta"));
        return delta > 0 && delta * 10_000 > old * config.number(SdA1Config.REAPPROVAL_BP, null);
    }

    public Doc changeTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if ("reject".equals(action)) return d.put("rejectReason", Data.str(params, "reason"));
        if (!"apply".equals(action)) return d;
        if (!config.bool(SdA1Config.AMEND_ENABLED, null)) throw new PlatformException.Invalid("Changing confirmed sales orders is switched off (configuration " + SdA1Config.AMEND_ENABLED + ").");
        String number = Data.str(d.data(), "order");
        Doc so = openOrder(number, true);
        Plan p = plan(so, d);
        orders.recheckCreditOnIncrease(so, p.newTotal());
        long version = Data.lng(so.data(), "orderVersion") + 1;
        List<Object> log = so.data().get("changeLog") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        log.add(Data.mapOf("version", version, "change", d.number(), "by", by.username(), "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(), "reason", Data.str(d.data(), "reason"), "oldTotal", p.oldTotal(), "newTotal", p.newTotal(), "changes", p.changes()));
        orders.updateOrder(number, by.username(), pls -> p.lines(), p.newTotal(), Data.mapOf("orderVersion", version, "changeLog", log));
        audit.record(AuditEvent.of(by.username(), "sd", "ORDER_AMENDED", "SD_ORDER", number).withBefore(Data.mapOf("total", p.oldTotal(), "version", version - 1)).withAfter(Data.mapOf("total", p.newTotal(), "version", version)).withDetail(d.number() + ": " + Data.str(d.data(), "reason")));
        return d.put("appliedVersion", version);
    }
}
