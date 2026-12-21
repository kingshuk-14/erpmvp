package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.EventPosting;
import com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Wave W3 Materials rules: outline agreements (MM-037), catalogue movements (MM-046, 047, 048, 053, 054, 068), revaluation and provisions (MM-066, 067, 069) and landed cost (MM-071, 078).
 * The posting documents never name an account. They ask {@link EventPosting} first, BEFORE any stock moves, and refuse when it says the event is unknown or the accounts are not determined (fail closed).
 */
@Service
public class MmW3Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final StockService stock;
    private final List<EventPosting> events;
    private final Clock clock;
    private final AuditLog audit;
    private final PostingApi posting;

    @Autowired
    public MmW3Service(RecordStores stores, ConfigApi config, StockService stock, List<EventPosting> events, Clock clock, AuditLog audit, PostingApi posting) {
        this.stores = stores; this.config = config; this.stock = stock; this.events = events; this.clock = clock; this.audit = audit; this.posting = posting;
    }

    public static final String CFG_REVAL_EVENT = "mm.revaluation.event", CFG_LANDED_EVENT = "mm.landedcost.event";

    private RecordStore mm() { return stores.of("mm"); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    private EventPosting poster() {
        if (events.isEmpty()) throw new PlatformException.Conflict("Finance posting events are not available; nothing is posted or moved.");
        return events.get(0);
    }

    // ---- MM-037 outline agreements -------------------------------------------------------------------------------------------------------------------

    public Doc outlineSave(Doc d) {
        requireOn(MmW3.CFG_OUTLINE, "Outline agreements");
        List<String> errors = new ArrayList<>();
        LocalDate from = LocalDate.parse(Data.str(d.data(), "validFrom")), to = LocalDate.parse(Data.str(d.data(), "validTo"));
        if (to.isBefore(from)) errors.add("Valid to must not be before valid from.");
        boolean value = "VALUE".equals(Data.str(d.data(), "agreementKind"));
        if (value && (d.data().get("targetValue") == null || Data.lng(d.data(), "targetValue") <= 0)) errors.add("A value agreement needs a target value above zero.");
        if (!value) {
            if (Data.lines(d.data()).isEmpty()) errors.add("A quantity agreement needs lines with target quantities.");
            for (Map<String, Object> l : Data.lines(d.data())) if (Qty.milli(l, "targetQty") <= 0) errors.add("Material " + Data.str(l, "material") + ": the target quantity must be above zero.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(value ? Data.lng(d.data(), "targetValue") : 0);
    }

    /** Orders that call off the agreement and still count (not cancelled or rejected). */
    private List<Doc> callOffs(String agreement, String exceptPo) {
        List<Doc> out = new ArrayList<>();
        for (Doc po : mm().list(RecordStore.Query.of(MmDocTypes.PO).data("outlineAgreement", agreement).limit(100_000)))
            if (!po.number().equals(exceptPo) && !"CANCELLED".equals(po.status()) && !"REJECTED".equals(po.status())) out.add(po);
        return out;
    }

    private static long lineValue(Map<String, Object> l) { return Qty.value(Qty.milli(l, "qty"), l.get("unitPrice") == null ? 0 : Data.lng(l, "unitPrice")); }

    /** Problems of a purchase order that names an outline agreement (empty when it names none or the switch is off). */
    public List<String> checkPo(Doc po) {
        String no = Data.str(po.data(), "outlineAgreement");
        if (no == null || !config.bool(MmW3.CFG_OUTLINE, null)) return List.of();
        Doc oa = mm().find(MmW3.OUTLINE, no).orElse(null);
        List<String> errors = new ArrayList<>();
        if (oa == null) return List.of("Outline agreement " + no + " does not exist.");
        if (!"ACTIVE".equals(oa.status())) errors.add("Outline agreement " + no + " is " + oa.status() + "; only an active agreement can be called off.");
        if (!oa.companyCode().equals(po.companyCode())) errors.add("The order's company code must be the agreement's (" + oa.companyCode() + ").");
        if (po.partnerId() != null && !po.partnerId().equals(oa.partnerId())) errors.add("The order's vendor must be the agreement's vendor (" + oa.partnerId() + ").");
        if (po.currency() != null && oa.currency() != null && !po.currency().equals(oa.currency())) errors.add("The order's currency must be the agreement's (" + oa.currency() + ").");
        LocalDate day = po.docDate() == null ? LocalDate.now(clock) : po.docDate();
        if (day.isBefore(LocalDate.parse(Data.str(oa.data(), "validFrom"))) || day.isAfter(LocalDate.parse(Data.str(oa.data(), "validTo")))) errors.add("The order date " + day + " is outside the validity of agreement " + no + ".");
        List<Doc> others = callOffs(no, po.number());
        if ("VALUE".equals(Data.str(oa.data(), "agreementKind"))) {
            long used = 0, now = 0;
            for (Doc o : others) for (Map<String, Object> l : Data.lines(o.data())) used += lineValue(l);
            for (Map<String, Object> l : Data.lines(po.data())) now += lineValue(l);
            long target = Data.lng(oa.data(), "targetValue");
            if (used + now > target) errors.add("Agreement " + no + ": " + (used + now) + " would be called off against a target of " + target + " (" + used + " already used).");
        } else {
            Map<String, Long> target = new LinkedHashMap<>(), used = new LinkedHashMap<>(), now = new LinkedHashMap<>();
            Map<String, Long> price = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(oa.data())) { target.merge(Data.str(l, "material"), Qty.milli(l, "targetQty"), Long::sum); if (l.get("agreedPrice") != null) price.put(Data.str(l, "material"), Data.lng(l, "agreedPrice")); }
            for (Doc o : others) for (Map<String, Object> l : Data.lines(o.data())) used.merge(String.valueOf(Data.str(l, "material")), Qty.milli(l, "qty"), Long::sum);
            for (Map<String, Object> l : Data.lines(po.data())) {
                String m = Data.str(l, "material");
                now.merge(String.valueOf(m), Qty.milli(l, "qty"), Long::sum);
                if (!target.containsKey(m)) errors.add("Material " + m + " is not in agreement " + no + ".");
                else if (price.containsKey(m) && l.get("unitPrice") != null && Data.lng(l, "unitPrice") != price.get(m)) errors.add("Material " + m + ": the price " + Data.lng(l, "unitPrice") + " differs from the agreed price " + price.get(m) + ".");
            }
            for (var e : now.entrySet()) if (target.containsKey(e.getKey()) && used.getOrDefault(e.getKey(), 0L) + e.getValue() > target.get(e.getKey()))
                errors.add("Material " + e.getKey() + ": " + Qty.text(used.getOrDefault(e.getKey(), 0L) + e.getValue()) + " would be called off against a target of " + Qty.text(target.get(e.getKey())) + ".");
        }
        return errors;
    }

    /** How much of an agreement has been called off. */
    public Map<String, Object> consumption(String agreement) {
        Doc oa = mm().find(MmW3.OUTLINE, agreement).orElseThrow(() -> new PlatformException.NotFound("Outline agreement " + agreement + " does not exist."));
        List<Doc> pos = callOffs(agreement, null);
        long value = 0;
        Map<String, Long> qty = new LinkedHashMap<>();
        List<String> numbers = new ArrayList<>();
        for (Doc po : pos) { numbers.add(po.number()); for (Map<String, Object> l : Data.lines(po.data())) { value += lineValue(l); qty.merge(String.valueOf(Data.str(l, "material")), Qty.milli(l, "qty"), Long::sum); } }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("agreement", agreement); out.put("kind", Data.str(oa.data(), "agreementKind")); out.put("status", oa.status()); out.put("orders", numbers);
        if ("VALUE".equals(Data.str(oa.data(), "agreementKind"))) { long t = Data.lng(oa.data(), "targetValue"); out.put("target", t); out.put("used", value); out.put("remaining", t - value); }
        else {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(oa.data())) { long t = Qty.milli(l, "targetQty"), u = qty.getOrDefault(Data.str(l, "material"), 0L); rows.add(Data.mapOf("material", Data.str(l, "material"), "target", Qty.text(t), "used", Qty.text(u), "remaining", Qty.text(t - u))); }
            out.put("lines", rows);
        }
        return out;
    }

    // ---- shared posting plumbing --------------------------------------------------------------------------------------------------------------------

    private record Part(String component, long amount, String valuationClass, String memo) {}

    private PostingRequest request(String event, Doc d, String type, String partner, String narration, List<Part> parts, String actor, boolean probe) {
        List<PostingRequest.Item> items = new ArrayList<>();
        for (Part p : parts) {
            Map<String, String> dims = new LinkedHashMap<>();
            if (p.valuationClass() != null) dims.put("materialGroup", p.valuationClass());
            items.add(new PostingRequest.Item(p.component(), probe ? Math.max(1, p.amount()) : p.amount(), dims, p.memo()));
        }
        Map<String, String> head = new LinkedHashMap<>();
        if (Data.str(d.data(), "plant") != null) head.put("plant", Data.str(d.data(), "plant"));
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        return new PostingRequest(event, d.companyCode(), date, d.currency(), "mm", type, d.number(), partner, narration, d.number(), head, items, List.of(), actor);
    }

    private void probe(String event, Doc d, String type, String partner, List<Part> parts, String actor) {
        if (event == null || event.isBlank()) throw new PlatformException.Conflict("No Finance business event is configured for " + d.kind() + " " + d.number() + "; nothing is posted or moved.");
        List<String> problems = poster().problems(request(event, d, type, partner, d.kind(), parts, actor, true));
        if (!problems.isEmpty()) throw new PlatformException.Conflict("Event " + event + " cannot be posted for company code " + d.companyCode() + ", so nothing was moved: " + String.join("; ", problems));
    }

    private static List<Part> merge(List<Part> parts) {
        Map<String, Part> m = new LinkedHashMap<>();
        for (Part p : parts) m.merge(p.component() + "|" + p.valuationClass(), p, (a, b) -> new Part(a.component(), a.amount() + b.amount(), a.valuationClass(), a.memo()));
        return new ArrayList<>(m.values());
    }

    private String valuationClass(String material, String plant) {
        var v = stock.valuations(material, plant);
        if (v.isEmpty()) throw new PlatformException.Invalid("Material " + material + " has no valuation setup for plant " + plant + ".");
        return v.get(0).valuationClass();
    }

    private Doc ref(String kind, String code) { return code == null ? null : mm().find("ref." + kind, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    // ---- MM-046/047/048/053/054/068 catalogue movements ----------------------------------------------------------------------------------------------

    public Doc catMoveSave(Doc d) {
        requireOn(MmW3.CFG_CATMOVE, "Catalogue movements");
        Doc t = ref(MmW3.MOVEMENT_TYPE, Data.str(d.data(), "movementType"));
        List<String> errors = new ArrayList<>();
        if (t == null) throw new PlatformException.Invalid("Movement type " + Data.str(d.data(), "movementType") + " is not an active movement type.");
        if (Data.bool(t.data(), "requireReason") && Data.str(d.data(), "reason") == null) errors.add("Movement type " + t.number() + " needs a reason code.");
        if (Data.str(d.data(), "reason") != null) {
            Doc r = ref(MmW3.REASON_CODE, Data.str(d.data(), "reason"));
            if (r == null) errors.add("Reason code " + Data.str(d.data(), "reason") + " is not an active reason code.");
            else { String ap = Data.str(r.data(), "appliesTo"); if (ap != null && java.util.Arrays.stream(ap.split(",")).noneMatch(x -> x.trim().equals(t.number()))) errors.add("Reason code " + r.number() + " is not for movement type " + t.number() + "."); }
        }
        if (Data.bool(t.data(), "requirePartner") && Data.str(d.data(), "partner") == null) errors.add("Movement type " + t.number() + " needs a vendor or customer.");
        if (Data.bool(t.data(), "requireReference") && Data.str(d.data(), "reference") == null) errors.add("Movement type " + t.number() + " needs a reference document.");
        String dir = Data.str(t.data(), "direction");
        if ("TRANSFER".equals(dir)) { String to = Data.str(d.data(), "toStorageLocation"); if (to == null || to.equals(Data.str(d.data(), "storageLocation"))) errors.add("A transfer needs a different target storage location."); }
        for (Map<String, Object> l : Data.lines(d.data())) if (Qty.milli(l, "qty") <= 0) errors.add("Material " + Data.str(l, "material") + ": the quantity must be above zero.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc catMovePost(Doc d, Principal by) {
        requireOn(MmW3.CFG_CATMOVE, "Catalogue movements");
        Doc t = ref(MmW3.MOVEMENT_TYPE, Data.str(d.data(), "movementType"));
        if (t == null) throw new PlatformException.Invalid("Movement type " + Data.str(d.data(), "movementType") + " is not an active movement type.");
        String dir = Data.str(t.data(), "direction"), event = Data.str(t.data(), "businessEvent"), plant = Data.str(d.data(), "plant"), from = Data.str(d.data(), "storageLocation"), to = Data.str(d.data(), "toStorageLocation");
        boolean free = Data.bool(t.data(), "receiptAtZero");
        // value preview, before anything moves
        List<Part> preview = new ArrayList<>();
        long est = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            long q = Qty.milli(l, "qty"), v;
            String cls = valuationClass(m, plant);
            if ("RECEIPT".equals(dir)) v = free ? 0 : l.get("unitPrice") != null ? Qty.value(q, Data.lng(l, "unitPrice")) : Qty.value(q, stock.unitPrice(m, plant));
            else v = Qty.value(q, stock.unitPrice(m, plant));
            est += v;
            preview.add(new Part("VALUE", v, cls, m));
        }
        long limit = t.data().get("approvalAbove") == null ? 0 : Data.lng(t.data(), "approvalAbove");
        if (limit > 0 && est > limit && by.username().equals(d.createdBy())) throw new PlatformException.Conflict("A movement worth " + est + " (above " + limit + ") must be posted by a second person, not by " + d.createdBy() + ".");
        boolean posts = event != null && !event.isBlank();
        List<Part> probeParts = merge(preview.stream().filter(p -> p.amount() > 0).toList());
        if (posts && !probeParts.isEmpty()) probe(event, d, "MM_CATMOVE", Data.str(d.data(), "partner"), probeParts, by.username());
        else if (posts && est == 0 && !"RECEIPT".equals(dir)) throw new PlatformException.Invalid("The movement has no value; check the prices of the materials.");
        // move
        List<Map<String, Object>> lines = new ArrayList<>();
        List<Part> actual = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            Map<String, Object> x = new LinkedHashMap<>(l);
            String m = Data.str(l, "material"), src = "CMV " + d.number();
            long q = Qty.milli(l, "qty"), v;
            switch (dir) {
                case "ISSUE" -> v = stock.issueInternal(m, plant, from, q, src, by.username()).inventoryValue();
                case "RECEIPT" -> {
                    long ov = free ? 0 : l.get("unitPrice") != null ? Qty.value(q, Data.lng(l, "unitPrice")) : Qty.value(q, stock.unitPrice(m, plant));
                    v = stock.receive(m, plant, from, q, ov, src, by.username()).inventoryValue();
                }
                default -> { v = Qty.value(q, stock.unitPrice(m, plant)); stock.transfer(m, plant, from, to, q, src, by.username()); }
            }
            x.put("lineValue", v); lines.add(x); total += v;
            if (v > 0) actual.add(new Part("VALUE", v, valuationClass(m, plant), m));
        }
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("lines", lines); data.put("postedValue", total);
        if (posts && total > 0) {
            PostingResult r = poster().post(request(event, d, "MM_CATMOVE", Data.str(d.data(), "partner"), d.kind(), merge(actual), by.username(), false));
            data.put("financeDocument", r.documentNumber());
        }
        audit(by, "CATMOVE_POSTED", d, "value " + total);
        return d.withData(data).withAmount(total);
    }

    public Doc catMoveReverse(Doc d, Map<String, Object> p, Principal by) {
        Doc t = ref(MmW3.MOVEMENT_TYPE, Data.str(d.data(), "movementType"));
        String dir = t == null ? Data.str(d.data(), "direction") : Data.str(t.data(), "direction");
        String plant = Data.str(d.data(), "plant"), from = Data.str(d.data(), "storageLocation"), to = Data.str(d.data(), "toStorageLocation"), src = "CMV " + d.number() + " reversal";
        if (Data.str(d.data(), "financeDocument") != null) poster().reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "financeDocument"), LocalDate.now(clock), String.valueOf(p.get("reason")), "mm", by.username()));
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            long q = Qty.milli(l, "qty"), v = l.get("lineValue") == null ? 0 : Data.lng(l, "lineValue");
            switch (dir == null ? "" : dir) {
                case "ISSUE" -> stock.receive(m, plant, from, q, v, src, by.username());
                case "RECEIPT" -> stock.issueInternal(m, plant, from, q, src, by.username());
                default -> stock.transfer(m, plant, to, from, q, src, by.username());
            }
        }
        audit(by, "CATMOVE_REVERSED", d, String.valueOf(p.get("reason")));
        return d;
    }

    // ---- MM-066/067/069 revaluation and provisions ---------------------------------------------------------------------------------------------------

    public Doc revalSave(Doc d) {
        requireOn(MmW3.CFG_REVAL, "Revaluation");
        boolean price = "PRICE".equals(Data.str(d.data(), "mode"));
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (price && l.get("newUnitPrice") == null) errors.add("Material " + Data.str(l, "material") + ": a new price is required.");
            if (!price && (l.get("provision") == null || Data.lng(l, "provision") == 0)) errors.add("Material " + Data.str(l, "material") + ": a provision amount other than zero is required.");
        }
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one material.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc revalPost(Doc d, Principal by) {
        requireOn(MmW3.CFG_REVAL, "Revaluation");
        String event = Data.str(d.data(), "businessEvent");
        if (event == null || event.isBlank()) event = config.string(CFG_REVAL_EVENT, d.companyCode());
        boolean price = "PRICE".equals(Data.str(d.data(), "mode"));
        String plant = Data.str(d.data(), "plant");
        List<Part> parts = new ArrayList<>();
        List<Long> changes = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material"), cls = valuationClass(m, plant);
            long change;
            if (price) {
                var v = stock.valuations(m, plant).get(0);
                if ("FIFO".equals(v.control())) throw new PlatformException.Invalid("Material " + m + " is valued by FIFO layers and cannot be revalued by price.");
                change = Qty.value(v.qtyMilli(), Data.lng(l, "newUnitPrice")) - v.value();
            } else change = Data.lng(l, "provision");
            changes.add(change);
            if (change != 0) parts.add(new Part(price ? (change > 0 ? "REVAL_UP" : "REVAL_DOWN") : (change > 0 ? "PROVISION_CREATE" : "PROVISION_RELEASE"), Math.abs(change), cls, m));
        }
        if (parts.isEmpty()) throw new PlatformException.Invalid("The revaluation changes nothing.");
        probe(event, d, "MM_REVAL", null, merge(parts), by.username());
        List<Map<String, Object>> lines = new ArrayList<>();
        long net = 0;
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            Map<String, Object> x = new LinkedHashMap<>(l);
            long change = price ? stock.revalue(Data.str(l, "material"), plant, Data.lng(l, "newUnitPrice"), "RVL " + d.number(), by.username()) : changes.get(i);
            x.put("change", change); lines.add(x); net += change; i++;
        }
        // the actual changes equal the preview: same valuation row, same transaction
        PostingResult r = poster().post(request(event, d, "MM_REVAL", null, d.kind(), merge(parts), by.username(), false));
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("lines", lines); data.put("postedValue", net); data.put("financeDocument", r.documentNumber());
        audit(by, "REVALUATION_POSTED", d, "net " + net);
        return d.withData(data).withAmount(Math.abs(net));
    }

    // ---- MM-071/078 landed cost --------------------------------------------------------------------------------------------------------------------

    public Doc landedSave(Doc d) {
        requireOn(MmW3.CFG_LANDED, "Landed cost");
        Doc gr = mm().find(MmDocTypes.GR, Data.str(d.data(), "goodsReceipt")).orElseThrow(() -> new PlatformException.Invalid("Goods receipt " + Data.str(d.data(), "goodsReceipt") + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!"POSTED".equals(gr.status())) errors.add("Goods receipt " + gr.number() + " is " + gr.status() + "; landed cost goes on a posted receipt.");
        if (!gr.companyCode().equals(d.companyCode())) errors.add("The company code must be the receipt's (" + gr.companyCode() + ").");
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) { if (Data.lng(l, "amount") <= 0) errors.add("Cost type " + Data.str(l, "costType") + ": the amount must be above zero."); total += Data.lng(l, "amount"); }
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one cost.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(total);
    }

    /** Largest-remainder split of the total over the weights, so the parts add up exactly. */
    static long[] split(long total, long[] weights) {
        long sum = 0;
        for (long w : weights) sum += w;
        long[] out = new long[weights.length];
        if (sum <= 0) return out;
        long given = 0;
        long[] rem = new long[weights.length];
        for (int i = 0; i < weights.length; i++) {
            BigDecimal exact = BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(weights[i]));
            out[i] = exact.divide(BigDecimal.valueOf(sum), 0, RoundingMode.DOWN).longValue();
            rem[i] = exact.remainder(BigDecimal.valueOf(sum)).longValue();
            given += out[i];
        }
        for (long left = total - given; left > 0; left--) {
            int best = -1;
            for (int i = 0; i < weights.length; i++) if (weights[i] > 0 && (best < 0 || rem[i] > rem[best])) best = i;
            out[best]++; rem[best] = -1;
        }
        return out;
    }

    public Doc landedPost(Doc d, Principal by) {
        requireOn(MmW3.CFG_LANDED, "Landed cost");
        String event = Data.str(d.data(), "businessEvent");
        if (event == null || event.isBlank()) event = config.string(CFG_LANDED_EVENT, d.companyCode());
        Doc gr = mm().find(MmDocTypes.GR, Data.str(d.data(), "goodsReceipt")).orElseThrow();
        Doc po = mm().find(MmDocTypes.PO, Data.str(gr.data(), "po")).orElseThrow();
        String plant = Data.str(d.data(), "plant");
        Map<Long, Map<String, Object>> pls = new LinkedHashMap<>();
        for (Map<String, Object> pl : Data.lines(po.data())) pls.put(Data.lng(pl, "lineNo"), pl);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(gr.data())) {
            Map<String, Object> pl = pls.get(Data.lng(l, "poLine"));
            if (pl == null || ServiceAccrual.isService(pl)) continue;
            rows.add(Data.mapOf("material", Data.str(pl, "material"), "qty", Qty.milli(l, "qty"), "value", Qty.value(Qty.milli(l, "qty"), pl.get("unitPrice") == null ? 0 : Data.lng(pl, "unitPrice"))));
        }
        if (rows.isEmpty()) throw new PlatformException.Invalid("Goods receipt " + gr.number() + " has no goods lines to allocate to.");
        boolean byQty = "QUANTITY".equals(Data.str(d.data(), "allocation"));
        long[] w = new long[rows.size()];
        for (int i = 0; i < w.length; i++) w[i] = byQty ? Data.lng(rows.get(i), "qty") : Data.lng(rows.get(i), "value");
        long total = d.amount();
        long[] share = split(total, w);
        if (java.util.Arrays.stream(w).sum() <= 0) throw new PlatformException.Invalid("The receipt lines have no " + (byQty ? "quantity" : "value") + " to allocate by.");
        // capitalise what is still on hand (moving average only); the rest is a variance
        List<Part> parts = new ArrayList<>();
        long[] capital = new long[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            String m = (String) rows.get(i).get("material");
            var v = stock.valuations(m, plant);
            String cls = valuationClass(m, plant);
            long recQty = Data.lng(rows.get(i), "qty"), onHand = Math.min(recQty, v.get(0).qtyMilli());
            capital[i] = "MOVING_AVERAGE".equals(v.get(0).control()) && recQty > 0 ? BigDecimal.valueOf(share[i]).multiply(BigDecimal.valueOf(onHand)).divide(BigDecimal.valueOf(recQty), 0, RoundingMode.HALF_UP).longValue() : 0;
            if (capital[i] > 0) parts.add(new Part("CAPITALISED", capital[i], cls, m));
            if (share[i] - capital[i] > 0) parts.add(new Part("VARIANCE", share[i] - capital[i], cls, m));
        }
        parts.add(new Part("TOTAL", total, null, "landed cost " + gr.number()));
        probe(event, d, "MM_LANDED", Data.str(d.data(), "vendor"), merge(parts), by.username());
        for (int i = 0; i < rows.size(); i++) if (capital[i] > 0 && !stock.addValue((String) rows.get(i).get("material"), plant, capital[i], "LCD " + d.number(), by.username()))
            throw new PlatformException.Conflict("The stock value of " + rows.get(i).get("material") + " changed; landed cost " + d.number() + " was not posted.");
        PostingResult r = poster().post(request(event, d, "MM_LANDED", Data.str(d.data(), "vendor"), d.kind(), merge(parts), by.username(), false));
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("financeDocument", r.documentNumber());
        List<Map<String, Object>> alloc = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) alloc.add(Data.mapOf("material", rows.get(i).get("material"), "allocated", share[i], "capitalised", capital[i], "variance", share[i] - capital[i]));
        data.put("allocation_result", alloc);
        audit(by, "LANDED_COST_POSTED", d, "total " + total);
        return d.withData(data);
    }

    // ---- MM-099 open GR/IR load --------------------------------------------------------------------------------------------------------------------

    public Doc grirLoadSave(Doc d) {
        requireOn(MmW3.CFG_GRIR_LOAD, "The opening load of open GR/IR balances");
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) if (Data.lng(l, "value") <= 0) errors.add("Order " + Data.str(l, "po") + ": the value must be above zero.");
        if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one open balance.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) total += Data.lng(l, "value");
        return d.withAmount(total);
    }

    /** Posts ONE opening-balance document: credit the GR/IR clearing account, debit the account named for the offset (the migration clearing account). The accounts are named in configuration; either blank = refused. */
    public Doc grirLoadPost(Doc d, Principal by) {
        requireOn(MmW3.CFG_GRIR_LOAD, "The opening load of open GR/IR balances");
        String grir = config.string(MmW3.CFG_GRIR_ACCOUNT, d.companyCode()), offset = config.string(MmW3.CFG_GRIR_OFFSET, d.companyCode());
        if (grir == null || grir.isBlank() || offset == null || offset.isBlank()) throw new PlatformException.Conflict("The GR/IR account and the offset account for the opening load are not configured (" + MmW3.CFG_GRIR_ACCOUNT + ", " + MmW3.CFG_GRIR_OFFSET + "); nothing is posted.");
        long total = d.amount();
        var r = new OpeningBalanceRequest(d.companyCode(), LocalDate.parse(Data.str(d.data(), "docDate")), "mm", "OPEN_GRIR_LOAD", d.number(), "Opening GR/IR balances " + d.number(), d.number(),
                List.of(new OpeningBalanceRequest.Line(offset.trim(), total, 0, null, null, "Opening GR/IR", null), new OpeningBalanceRequest.Line(grir.trim(), 0, total, null, null, "Opening GR/IR", null)), by.username());
        PostingResult res = posting.postOpening(r);
        audit(by, "GRIR_LOAD_POSTED", d, "total " + total);
        return d.put("financeDocument", res.documentNumber());
    }

    private void audit(Principal by, String action, Doc d, String detail) {
        audit.record(com.alphaxine.alphavyne.platform.audit.api.AuditEvent.of(by.username(), "mm", action, "MM_" + d.kind(), d.number()).withDetail(detail));
    }
}
