package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmA1Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmA1Config;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * MM-031: changes to a released purchase order. A PO change document names the order and the lines to change; when applied the order gets a new version and a change log entry. A value change above the
 * configured limit goes through the document's approval chain first (the document engine routes {@code apply} when {@link #needsApproval} says so). Quantities cannot fall below what was received or invoiced
 * and an invoiced line's price is fixed.
 */
@Service
public class PoChangeService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public PoChangeService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock) { this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of("mm"); }

    private record Plan(List<Map<String, Object>> lines, long oldTotal, long newTotal, List<Map<String, Object>> changes) {}

    private Plan plan(Doc po, Doc change, Principal by) {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(po.data())) lines.add(new LinkedHashMap<>(l));
        List<Map<String, Object>> changes = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        long oldTotal = 0, newTotal = 0;
        for (Map<String, Object> l : lines) oldTotal += Data.lng(l, "netAmount");
        for (Map<String, Object> c : Data.lines(change.data())) {
            long no = Data.lng(c, "lineNo");
            Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == no).findFirst().orElse(null);
            if (l == null) { errors.add("The order has no line " + no + "."); continue; }
            if (c.get("qty") != null && !c.get("qty").toString().isBlank()) {
                long q = Qty.milli(c.get("qty"));
                if (q <= 0) errors.add("Line " + no + ": the quantity must be positive.");
                else if (q < Data.lng(l, "receivedMilli")) errors.add("Line " + no + ": " + Qty.text(Data.lng(l, "receivedMilli")) + " were already received; the quantity cannot go below that.");
                else if (q < Data.lng(l, "invoicedMilli")) errors.add("Line " + no + ": " + Qty.text(Data.lng(l, "invoicedMilli")) + " were already invoiced; the quantity cannot go below that.");
                else if (q != Data.lng(l, "qtyMilli")) { changes.add(Data.mapOf("lineNo", no, "field", "qty", "from", Data.lng(l, "qtyMilli"), "to", q)); l.put("qtyMilli", q); l.put("qty", Qty.of(q)); }
            }
            if (c.get("unitPrice") != null && !c.get("unitPrice").toString().isBlank()) {
                long pr = Data.lng(c, "unitPrice");
                if (pr < 0) errors.add("Line " + no + ": the price must not be negative.");
                else if (pr != Data.lng(l, "unitPrice")) {
                    if (Data.lng(l, "invoicedMilli") > 0) errors.add("Line " + no + ": already invoiced; its price can no longer be changed.");
                    else {
                        String why = priceCheck(po, l, pr, by);   // MM-034: a price away from the purchasing price condition needs mm.po.price_override
                        if (why != null) { errors.add("Line " + no + ": " + why); continue; }
                        changes.add(Data.mapOf("lineNo", no, "field", "unitPrice", "from", Data.lng(l, "unitPrice"), "to", pr)); l.put("unitPrice", pr);
                    }
                }
            }
            String dd = Data.str(c, "deliveryDate");
            if (dd != null) {
                try { LocalDate.parse(dd); } catch (RuntimeException e) { errors.add("Line " + no + ": the delivery date must be YYYY-MM-DD."); continue; }
                if (!dd.equals(Data.str(l, "deliveryDate"))) { changes.add(Data.mapOf("lineNo", no, "field", "deliveryDate", "from", String.valueOf(Data.str(l, "deliveryDate")), "to", dd)); l.put("deliveryDate", dd); }
            }
        }
        if (changes.isEmpty() && errors.isEmpty()) errors.add("The change document changes nothing.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        for (Map<String, Object> l : lines) { long net = Qty.value(Data.lng(l, "qtyMilli"), Data.lng(l, "unitPrice")); l.put("netAmount", net); newTotal += net; }
        return new Plan(lines, oldTotal, newTotal, changes);
    }

    private Doc releasedOrder(String number, boolean lock) {
        Doc po = (lock ? store().findForUpdate(MmDocTypes.PO, number) : store().find(MmDocTypes.PO, number)).orElseThrow(() -> new PlatformException.Invalid("Purchase order " + number + " does not exist."));
        if (!List.of("RELEASED", "PARTIALLY_RECEIVED").contains(po.status())) throw new PlatformException.Invalid("Only a released or partly received order can be changed this way; " + number + " is " + po.status() + (po.status().equals("DRAFT") ? " (edit it directly)." : "."));
        return po;
    }

    /** Wave B1 (MM-034): the price check of a new purchase order also applies to a price entered by a change document, while {@code mm.po.change_price_check} is on. Null = fine. */
    private String priceCheck(Doc po, Map<String, Object> line, long price, Principal by) {
        if (by == null || !config.bool(com.alphaxine.alphavyne.mm.api.MmB1.CFG_CHANGE_PRICE_CHECK, po.companyCode())) return null;
        if (Data.str(line, "contract") != null || "SERVICE".equals(Data.str(line, "lineKind"))) return null;
        String plant = po.data().get("plant") == null ? null : String.valueOf(po.data().get("plant"));
        long cond = PriceOverride.conditionPrice(store(), po.partnerId(), Data.str(line, "material"), plant, po.docDate() == null ? LocalDate.now(clock) : po.docDate(), Data.lng(line, "qtyMilli"));
        if (cond <= 0 || cond == price || by.has(PriceOverride.PERMISSION)) return null;
        return "the purchasing price condition for this vendor and material is " + cond + ", not " + price + "; a different price needs the permission " + PriceOverride.PERMISSION + ".";
    }

    /** Validates the change against the order as it is now and stores the totals on the document. */
    public Doc beforeSave(Doc d, Principal by) {
        if (!config.bool(MmA1Config.AMEND_ENABLED, null)) throw new PlatformException.Invalid("Changing released purchase orders is switched off (configuration " + MmA1Config.AMEND_ENABLED + ").");
        Doc po = releasedOrder(Data.str(d.data(), "po"), false);
        Plan p = plan(po, d, by);
        Doc x = d.put("oldTotal", p.oldTotal()).put("newTotal", p.newTotal()).put("valueDelta", p.newTotal() - p.oldTotal()).withCurrency(po.currency()).withAmount(Math.abs(p.newTotal() - p.oldTotal()));
        // company code and partner follow the order, so approval chains and scope checks see the same company and vendor
        return new Doc(x.id(), x.kind(), x.number(), po.companyCode(), x.status(), po.partnerId(), x.docDate(), x.currency(), x.amount(), x.data(), x.createdBy(), x.createdAt(), x.updatedBy(), x.updatedAt(), x.version());
    }

    /** True if the value moves by more than the configured share of the old value: the {@code apply} action then goes through the approval chain. */
    public boolean needsApproval(Doc d, String action) {
        if (!"apply".equals(action)) return false;
        long old = Data.lng(d.data(), "oldTotal"), delta = Math.abs(Data.lng(d.data(), "valueDelta"));
        return delta > 0 && delta * 10_000 > old * config.number(MmA1Config.REAPPROVAL_BP, null);
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if ("reject".equals(action)) return d.put("rejectReason", Data.str(params, "reason"));
        if (!"apply".equals(action)) return d;
        if (!config.bool(MmA1Config.AMEND_ENABLED, null)) throw new PlatformException.Invalid("Changing released purchase orders is switched off (configuration " + MmA1Config.AMEND_ENABLED + ").");
        String number = Data.str(d.data(), "po");
        Doc po = releasedOrder(number, true);
        Plan p = plan(po, d, by);   // re-checked against the order as it is at this moment
        long version = Data.lng(po.data(), "poVersion") + 1;
        List<Object> log = po.data().get("changeLog") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        log.add(Data.mapOf("version", version, "change", d.number(), "by", by.username(), "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(), "reason", Data.str(d.data(), "reason"), "oldTotal", p.oldTotal(), "newTotal", p.newTotal(), "changes", p.changes()));
        Map<String, Object> m = new LinkedHashMap<>(po.data());
        m.put("lines", p.lines()); m.put("poVersion", version); m.put("changeLog", log);
        if (Data.str(d.data(), "vendorNote") != null) m.put("changeNote", Data.str(d.data(), "vendorNote"));
        Doc n = new Doc(po.id(), po.kind(), po.number(), po.companyCode(), po.status(), po.partnerId(), po.docDate(), po.currency(), p.newTotal(), m, po.createdBy(), po.createdAt(), by.username(), Instant.now(clock).truncatedTo(ChronoUnit.MICROS), po.version());
        if (!store().update(n)) throw new PlatformException.Conflict("Purchase order " + number + " was changed meanwhile; try again.");
        audit.record(AuditEvent.of(by.username(), "mm", "PO_AMENDED", "MM_PO", number).withBefore(Data.mapOf("total", p.oldTotal(), "version", version - 1)).withAfter(Data.mapOf("total", p.newTotal(), "version", version)).withDetail(d.number() + ": " + Data.str(d.data(), "reason")));
        return d.put("appliedVersion", version);
    }
}
