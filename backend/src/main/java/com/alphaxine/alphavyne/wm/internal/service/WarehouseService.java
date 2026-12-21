package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WarehouseApi;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Warehouse rules: bins and storage types, stock per bin, directed putaway (fixed bin, add to existing, next empty), picking (FIFO / largest first) and the
 * confirmation of transfer tasks. A storage location with at least one bin is "managed": goods receipts land in its receiving bin, goods issues consume
 * what picking staged in its issue bin.
 */
@Service
public class WarehouseService implements WarehouseApi {
    public static final String BINSTOCK = "BINSTOCK";
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;

    public WarehouseService(RecordStores stores, NumberingApi numbering, AuditLog audit, Clock clock) {
        this.stores = stores;
        this.numbering = numbering;
        this.audit = audit;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("wm"); }

    private WmW4Service w4;

    /** Wave W4 rules (optional so that the module works without them; every behaviour is behind a switch that defaults to off). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW4(WmW4Service w4) { this.w4 = w4; }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    static String binKey(String plant, String sloc, String code) { return plant + "|" + sloc + "|" + code; }

    static String stockKey(String material, String plant, String sloc, String bin) { return material + "|" + plant + "|" + sloc + "|" + bin; }

    // ---- bins ---------------------------------------------------------------------------------------------------------------------

    List<Doc> bins(String plant, String sloc) {
        List<Doc> out = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(WmDocTypes.BIN).data("loc", plant + "|" + sloc).limit(5000))) out.add(b);
        out.sort(Comparator.comparing(b -> Data.str(b.data(), "binCode")));
        return out;
    }

    Optional<Doc> bin(String plant, String sloc, String code) { return store().list(RecordStore.Query.of(WmDocTypes.BIN).data("key", binKey(plant, sloc, code)).limit(2)).stream().findFirst(); }

    String role(Doc bin) {
        return store().find("ref." + WmDocTypes.STORAGE_TYPE, Data.str(bin.data(), "storageType")).map(t -> Data.str(t.data(), "role")).orElse("STORAGE");
    }

    Doc storageType(Doc bin) { return store().find("ref." + WmDocTypes.STORAGE_TYPE, Data.str(bin.data(), "storageType")).orElse(null); }

    Doc beforeSaveBin(Doc d) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), code = Data.str(d.data(), "binCode").toUpperCase(java.util.Locale.ROOT);
        List<String> errors = new ArrayList<>();
        if (!code.matches("[A-Z0-9][A-Z0-9\\-]{0,19}")) errors.add("Bin code must be 1-20 characters: A-Z, 0-9 and -.");
        if (!sloc.matches("[A-Za-z0-9\\-]{1,10}")) errors.add("Storage location must be 1-10 characters: letters, digits and -.");
        String key = binKey(plant, sloc, code);
        for (Doc o : store().list(RecordStore.Query.of(WmDocTypes.BIN).data("key", key).limit(5))) if (!o.number().equals(d.number())) errors.add("Bin " + code + " already exists in " + plant + "/" + sloc + " (" + o.number() + ").");
        Doc type = store().find("ref." + WmDocTypes.STORAGE_TYPE, Data.str(d.data(), "storageType")).orElse(null);
        String role = type == null ? "STORAGE" : Data.str(type.data(), "role");
        if (!role.equals("STORAGE")) {
            for (Doc o : bins(plant, sloc)) if (!o.number().equals(d.number()) && role(o).equals(role)) errors.add("Plant " + plant + " storage location " + sloc + " already has a " + role.toLowerCase() + " bin (" + Data.str(o.data(), "binCode") + ").");
            if (Data.str(d.data(), "fixedMaterial") != null) errors.add("A " + role.toLowerCase() + " bin cannot have a fixed material.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new java.util.LinkedHashMap<>(d.data());
        m.put("binCode", code); m.put("key", key); m.put("loc", plant + "|" + sloc);
        Doc out = d.withData(m);
        return w4 == null ? out : w4.binSave(out);
    }

    // ---- stock per bin ----------------------------------------------------------------------------------------------------------------

    private Doc stockRow(String material, String plant, String sloc, String bin) {
        return store().getOrCreateForUpdate(new Doc(0, BINSTOCK, stockKey(material, plant, sloc, bin), null, "ACTIVE", null, null, null, 0,
                Data.mapOf("material", material, "plant", plant, "storageLocation", sloc, "bin", bin, "qtyMilli", 0L, "since", ""), "system", now(), "system", now(), 0));
    }

    void adjust(String material, String plant, String sloc, String bin, long delta, String actor) {
        Doc r = stockRow(material, plant, sloc, bin);
        long cur = Data.lng(r.data(), "qtyMilli");
        long next = cur + delta;
        if (next < 0) throw new PlatformException.Invalid("Bin " + bin + " holds " + Qty.text(cur) + " of material " + material + "; cannot take " + Qty.text(-delta) + ".");
        Map<String, Object> d = new LinkedHashMap<>(r.data());
        d.put("qtyMilli", next);
        if (cur == 0 && delta > 0) d.put("since", now().toString());
        if (!store().update(new Doc(r.id(), r.kind(), r.number(), r.companyCode(), r.status(), null, null, null, 0, d, r.createdBy(), r.createdAt(), actor, now(), r.version()))) {
            throw new PlatformException.Conflict("Bin stock of " + material + " in " + bin + " was changed concurrently; retry.");
        }
    }

    public record BinStockRow(String plant, String storageLocation, String bin, String binDocument, String role, String storageType, String material, long qtyMilli, long reservedOutMilli,
                              long reservedInMilli, long availableMilli, String since) {}

    private long reserved(String plant, String sloc, String bin, String material, boolean outbound) { return reserved(plant, sloc, bin, material, outbound, null); }

    private long reserved(String plant, String sloc, String bin, String material, boolean outbound, String excludeTask) {
        long sum = 0;
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000))) {
            if (t.number().equals(excludeTask) || !material.equals(Data.str(t.data(), "material"))) continue;
            if (bin.equals(Data.str(t.data(), outbound ? "fromBin" : "toBin"))) sum += Qty.milli(t.data(), "qty");
        }
        return sum;
    }

    long binLoadPublic(String plant, String sloc, String bin) { return binLoad(plant, sloc, bin, null); }

    /** Everything held in, or on its way to, a bin (all materials), ignoring one open task (the one being checked). */
    private long binLoad(String plant, String sloc, String bin, String excludeTask) {
        long sum = 0;
        for (Doc r : store().list(RecordStore.Query.of(BINSTOCK).limit(20000))) {
            if (plant.equals(Data.str(r.data(), "plant")) && sloc.equals(Data.str(r.data(), "storageLocation")) && bin.equals(Data.str(r.data(), "bin"))) sum += Data.lng(r.data(), "qtyMilli");
        }
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000))) {
            if (!t.number().equals(excludeTask) && bin.equals(Data.str(t.data(), "toBin"))) sum += Qty.milli(t.data(), "qty");
        }
        return sum;
    }

    public List<BinStockRow> binStock(String plant, String sloc, String material) {
        List<BinStockRow> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(BINSTOCK).limit(20000))) {
            if (plant != null && !plant.equals(Data.str(r.data(), "plant"))) continue;
            if (sloc != null && !sloc.equals(Data.str(r.data(), "storageLocation"))) continue;
            if (material != null && !material.equals(Data.str(r.data(), "material"))) continue;
            long q = Data.lng(r.data(), "qtyMilli");
            String p = Data.str(r.data(), "plant"), s = Data.str(r.data(), "storageLocation"), b = Data.str(r.data(), "bin"), m = Data.str(r.data(), "material");
            Doc bd = bin(p, s, b).orElse(null);
            if (q == 0 && bd == null) continue;
            long ro = reserved(p, s, b, m, true), ri = reserved(p, s, b, m, false);
            Doc st = bd == null ? null : storageType(bd);
            out.add(new BinStockRow(p, s, b, bd == null ? null : bd.number(), bd == null ? null : role(bd), st == null ? null : st.number(), m, q, ro, ri, q - ro, Data.str(r.data(), "since")));
        }
        out.removeIf(r -> r.qtyMilli() == 0 && r.reservedInMilli() == 0);
        out.sort(Comparator.comparing(BinStockRow::plant).thenComparing(BinStockRow::storageLocation).thenComparing(BinStockRow::bin).thenComparing(BinStockRow::material));
        return out;
    }

    long onHand(String material, String plant, String sloc, String bin) {
        return store().find(BINSTOCK, stockKey(material, plant, sloc, bin)).map(r -> Data.lng(r.data(), "qtyMilli")).orElse(0L);
    }

    // ---- putaway suggestion -------------------------------------------------------------------------------------------------------------

    public record Suggestion(String bin, String strategy, String reason) {}

    /** One destination bin of a putaway and how much of the quantity it takes. */
    public record PutawayLine(String bin, long qtyMilli, String strategy, String reason) {}

    private record Cand(String bin, long pre, int rank, long key, String strategy, String why, long room) {}

    static long seqOf(Doc b) { return b.data().get("sequence") == null ? 1_000_000L : Data.lng(b.data(), "sequence"); }

    /**
     * The storage bins that can take (part of) a quantity, best first. Each bin follows the putaway strategy of its storage type: FIXED_BIN (the bin reserved for the material),
     * ADD_TO_EXISTING (a bin already holding it), NEXT_EMPTY_BIN, NEAREST_BIN (lowest bin sequence, i.e. nearest to the receiving area, empty or holding the material) and
     * BEST_FIT (the bin whose free capacity is just enough). Ranks come first, then the strategy's own key, then the bin code.
     *
     * @param whole true: the bin must take the whole quantity; false: any bin with free room qualifies (for a split putaway)
     */
    private List<Cand> candidates(String plant, String sloc, String material, long qtyMilli, boolean whole) {
        List<Cand> out = new ArrayList<>();
        for (Doc b : bins(plant, sloc)) {
            if (!"ACTIVE".equals(b.status()) || !role(b).equals("STORAGE")) continue;
            String code = Data.str(b.data(), "binCode");
            Doc type = storageType(b);
            String strategy = type == null || Data.str(type.data(), "putawayStrategy") == null ? "NEXT_EMPTY_BIN" : Data.str(type.data(), "putawayStrategy");
            String fixed = Data.str(b.data(), "fixedMaterial");
            if (fixed != null && !fixed.equals(material)) continue;
            long pre = 0;
            if (w4 != null) { java.util.OptionalLong o = w4.putawayPre(b, material); if (o.isEmpty()) continue; pre = o.getAsLong(); }
            long cap = b.data().get("capacity") == null ? 0 : Qty.milli(b.data(), "capacity");
            long held = onHand(material, plant, sloc, code), inbound = reserved(plant, sloc, code, material, false);
            long load = binLoad(plant, sloc, code, null), other = load - held - inbound;
            long room = cap > 0 ? cap - load : Long.MAX_VALUE / 4;
            if (whole ? room < qtyMilli : room <= 0) continue;
            int rank;
            long key = 0;
            String why;
            switch (strategy) {
                case "FIXED_BIN" -> { if (fixed == null) continue; rank = 1; why = "fixed bin of this material"; }
                case "ADD_TO_EXISTING" -> { if (held + inbound <= 0) continue; rank = 2; why = "already holds this material"; }
                case "NEAREST_BIN" -> { rank = 3; key = seqOf(b); why = "nearest bin (sequence " + (seqOf(b) >= 1_000_000L ? "not set" : seqOf(b)) + ")"; }
                case "BEST_FIT" -> { if (cap <= 0) continue; rank = 3; key = room - qtyMilli; why = "best fit (" + Qty.text(Math.max(0, room - qtyMilli)) + " free after putaway)"; }
                default -> { if (held + inbound + other > 0 || fixed != null && !fixed.equals(material)) continue; rank = 4; why = "first empty bin"; }
            }
            out.add(new Cand(code, pre, rank, key, strategy, why, room));
        }
        out.sort(java.util.Comparator.comparingLong(Cand::pre).thenComparingInt(Cand::rank).thenComparingLong(Cand::key).thenComparing(Cand::bin));
        return out;
    }

    /** Best destination bin for a quantity, or empty if no single bin of the storage location can take it. */
    public Optional<Suggestion> suggestPutaway(String plant, String sloc, String material, long qtyMilli) {
        return candidates(plant, sloc, material, qtyMilli, true).stream().findFirst().map(c -> new Suggestion(c.bin(), c.strategy(), c.why()));
    }

    /** Putaway plan: one bin when one can take everything, otherwise the quantity is split over the bins in strategy order; any part no bin can take is returned with an empty bin. */
    public List<PutawayLine> planPutaway(String plant, String sloc, String material, long qtyMilli) {
        if (qtyMilli <= 0) throw new PlatformException.Invalid("Quantity must be greater than zero.");
        Optional<Suggestion> one = suggestPutaway(plant, sloc, material, qtyMilli);
        if (one.isPresent()) return List.of(new PutawayLine(one.get().bin(), qtyMilli, one.get().strategy(), one.get().reason()));
        List<PutawayLine> out = new ArrayList<>();
        long left = qtyMilli;
        for (Cand c : candidates(plant, sloc, material, qtyMilli, false)) {
            if (left <= 0) break;
            long take = Math.min(left, c.room());
            out.add(new PutawayLine(c.bin(), take, c.strategy(), c.why() + ", split"));
            left -= take;
        }
        if (left > 0) out.add(new PutawayLine("", left, "NONE", "no bin has room"));
        return out;
    }

    // ---- tasks ----------------------------------------------------------------------------------------------------------------------------

    Doc beforeSaveTask(Doc d) {
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), type = Data.str(d.data(), "taskType"), material = Data.str(d.data(), "material");
        String from = Data.str(d.data(), "fromBin"), to = Data.str(d.data(), "toBin");
        long qty = Qty.milli(d.data(), "qty");
        List<String> errors = new ArrayList<>();
        if (qty <= 0) errors.add("Quantity must be greater than zero.");
        Doc fb = bin(plant, sloc, from).orElse(null), tb = bin(plant, sloc, to).orElse(null);
        if (fb == null) errors.add("Bin " + from + " does not exist in " + plant + "/" + sloc + ".");
        if (tb == null) errors.add("Bin " + to + " does not exist in " + plant + "/" + sloc + ".");
        if (from.equals(to)) errors.add("From bin and to bin are the same.");
        if (fb != null && tb != null && errors.isEmpty()) {
            checkTask(d, fb, tb, type, material, qty, errors, d.number());
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("loc", plant + "|" + sloc);
        return d.withData(m);
    }

    /** Rules shared by creating, editing and confirming a task. {@code self} is the task's own number: its reservations are ignored (null for a new task). */
    private void checkTask(Doc task, Doc fb, Doc tb, String type, String material, long qty, List<String> errors, String self) {
        String plant = Data.str(task.data(), "plant"), sloc = Data.str(task.data(), "storageLocation");
        String fcode = Data.str(fb.data(), "binCode"), tcode = Data.str(tb.data(), "binCode");
        if (!"ACTIVE".equals(fb.status())) errors.add("Bin " + fcode + " is blocked.");
        if (!"ACTIVE".equals(tb.status())) errors.add("Bin " + tcode + " is blocked.");
        switch (type) {
            case "PUTAWAY" -> { if (!role(fb).equals("RECEIVING")) errors.add("A putaway task must start at the receiving bin."); if (!role(tb).equals("STORAGE")) errors.add("A putaway task must end in a storage bin."); }
            case "PICK" -> { if (!role(fb).equals("STORAGE")) errors.add("A pick task must start in a storage bin."); if (!role(tb).equals("ISSUING")) errors.add("A pick task must end at the issue bin."); }
            case "CROSSDOCK" -> { if (!role(fb).equals("RECEIVING")) errors.add("A cross-dock task must start at the receiving bin."); if (!role(tb).equals("ISSUING")) errors.add("A cross-dock task must end at the issue bin."); }
            default -> { if (!role(fb).equals("STORAGE") || !role(tb).equals("STORAGE")) errors.add("A transfer task moves stock between storage bins."); }
        }
        long available = onHand(material, plant, sloc, fcode) - reserved(plant, sloc, fcode, material, true, self);
        if (available < qty) errors.add("Bin " + fcode + " has only " + Qty.text(Math.max(0, available)) + " of material " + material + " available (stock less open tasks); " + Qty.text(qty) + " requested.");
        String fixed = Data.str(tb.data(), "fixedMaterial");
        if (fixed != null && !fixed.equals(material)) errors.add("Bin " + tcode + " is reserved for material " + fixed + ".");
        long cap = tb.data().get("capacity") == null ? 0 : Qty.milli(tb.data(), "capacity");
        if (cap > 0 && role(tb).equals("STORAGE")) {
            long load = binLoad(plant, sloc, tcode, self);
            if (load + qty > cap) errors.add("Bin " + tcode + " capacity " + Qty.text(cap) + " would be exceeded (" + Qty.text(load) + " held or inbound, " + Qty.text(qty) + " more).");
        }
        if (w4 != null) w4.taskChecks(task, fb, tb, material, qty, errors, self);
    }

    Doc onTaskTransition(Doc t, String action, Map<String, Object> params, Principal by) {
        if (!"confirm".equals(action)) return t;
        String plant = Data.str(t.data(), "plant"), sloc = Data.str(t.data(), "storageLocation"), material = Data.str(t.data(), "material");
        String from = Data.str(t.data(), "fromBin"), to = Data.str(params, "toBin") != null ? Data.str(params, "toBin").toUpperCase(java.util.Locale.ROOT) : Data.str(t.data(), "toBin");
        if (to == null || to.isBlank()) throw new PlatformException.Invalid("Name the destination bin: this task has no suggested bin.");
        long qty = Qty.milli(t.data(), "qty");
        Doc fb = bin(plant, sloc, from).orElseThrow(() -> new PlatformException.Invalid("Bin " + from + " does not exist."));
        Doc tb = bin(plant, sloc, to).orElseThrow(() -> new PlatformException.Invalid("Bin " + to + " does not exist in " + plant + "/" + sloc + "."));
        List<String> errors = new ArrayList<>();
        checkTask(t, fb, tb, Data.str(t.data(), "taskType"), material, qty, errors, t.number());
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        adjust(material, plant, sloc, from, -qty, by.username());
        adjust(material, plant, sloc, to, qty, by.username());
        return t.put("toBin", to).put("confirmedBy", by.username());
    }

    Doc newTask(String type, String plant, String sloc, String material, long qty, String from, String to, String reference, String actor) {
        Instant at = now();
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("taskType", type); d.put("plant", plant); d.put("storageLocation", sloc); d.put("material", material); d.put("qty", Qty.of(qty));
        d.put("fromBin", from); d.put("toBin", to == null ? "" : to); if (reference != null) d.put("reference", reference); d.put("loc", plant + "|" + sloc); d.put("system", true);
        Doc t = store().insert(new Doc(0, WmDocTypes.TASK, numbering.next("WM_TASK", "*", 0), null, "OPEN", null, null, null, 0, d, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "wm", "TASK_CREATED", "WM_TASK", t.number()).withDetail(type + " " + Qty.text(qty) + " of " + material + " " + from + " to " + (to == null ? "(open)" : to)));
        return t;
    }

    /** Cancels an open task (package-internal: waves and cross-docks undo what they planned). */
    void cancelTask(String number, String actor) {
        Doc lock = store().findForUpdate(WmDocTypes.TASK, number).orElseThrow();
        if (!"OPEN".equals(lock.status())) throw new PlatformException.Invalid("Task " + number + " is " + lock.status() + ", not open.");
        store().update(new Doc(lock.id(), lock.kind(), lock.number(), null, "CANCELLED", null, null, null, 0, lock.data(), lock.createdBy(), lock.createdAt(), actor, now(), lock.version()));
    }

    /** Changes the quantity of an open task (a goods receipt's putaway task shrinks when part of it is cross-docked). */
    void setTaskQty(String number, long qtyMilli, String actor) {
        Doc lock = store().findForUpdate(WmDocTypes.TASK, number).orElseThrow();
        Map<String, Object> d = new LinkedHashMap<>(lock.data());
        d.put("qty", Qty.of(qtyMilli));
        store().update(new Doc(lock.id(), lock.kind(), lock.number(), null, lock.status(), null, null, null, 0, d, lock.createdBy(), lock.createdAt(), actor, now(), lock.version()));
    }

    // ---- WarehouseApi --------------------------------------------------------------------------------------------------------------------------

    @Override
    public boolean isManaged(String plant, String sloc) { return !bins(plant, sloc).isEmpty(); }

    Doc zone(String plant, String sloc, String role) {
        return bins(plant, sloc).stream().filter(b -> "ACTIVE".equals(b.status()) && role(b).equals(role)).findFirst()
                .orElseThrow(() -> new PlatformException.Invalid("Storage location " + plant + "/" + sloc + " is managed by WM but has no active " + role.toLowerCase() + " bin; set one up under Warehouse, Storage bins."));
    }

    @Override
    public void receive(String plant, String sloc, String material, long qtyMilli, String reference, String actor) {
        Doc rb = zone(plant, sloc, "RECEIVING");
        String code = Data.str(rb.data(), "binCode");
        adjust(material, plant, sloc, code, qtyMilli, actor);
        for (PutawayLine l : planPutaway(plant, sloc, material, qtyMilli)) newTask("PUTAWAY", plant, sloc, material, l.qtyMilli(), code, l.bin().isEmpty() ? null : l.bin(), reference, actor);
    }

    @Override
    public void reverseReceipt(String plant, String sloc, String material, long qtyMilli, String reference, String actor) {
        Doc rb = zone(plant, sloc, "RECEIVING");
        String code = Data.str(rb.data(), "binCode");
        long free = onHand(material, plant, sloc, code) - reserved(plant, sloc, code, material, true);
        // open putaway tasks of this receipt are cancelled; confirmed ones mean the goods already moved
        long cancellable = 0;
        List<Doc> mine = new ArrayList<>();
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000))) {
            if (material.equals(Data.str(t.data(), "material")) && reference != null && reference.equals(Data.str(t.data(), "reference")) && code.equals(Data.str(t.data(), "fromBin"))) { mine.add(t); cancellable += Qty.milli(t.data(), "qty"); }
        }
        if (free + cancellable < qtyMilli || cancellable < qtyMilli) {
            throw new PlatformException.Invalid("The goods of " + reference + " have already been put away (" + Qty.text(Math.max(0, qtyMilli - cancellable)) + " of material " + material + " left the receiving bin); move them back with a transfer task before reversing the receipt.");
        }
        long remaining = qtyMilli;
        for (Doc t : mine) {
            if (remaining <= 0) break;
            Doc lock = store().findForUpdate(WmDocTypes.TASK, t.number()).orElseThrow();
            store().update(new Doc(lock.id(), lock.kind(), lock.number(), null, "CANCELLED", null, null, null, 0, lock.data(), lock.createdBy(), lock.createdAt(), actor, now(), lock.version()));
            remaining -= Qty.milli(lock.data(), "qty");
        }
        adjust(material, plant, sloc, code, -qtyMilli, actor);
        if (remaining < 0) newTask("PUTAWAY", plant, sloc, material, -remaining, code, suggestPutaway(plant, sloc, material, -remaining).map(Suggestion::bin).orElse(null), reference, actor);
    }

    @Override
    public void issue(String plant, String sloc, String material, long qtyMilli, String reference, String actor) {
        Doc ib = zone(plant, sloc, "ISSUING");
        String code = Data.str(ib.data(), "binCode");
        long staged = onHand(material, plant, sloc, code);
        if (staged < qtyMilli) {
            throw new PlatformException.Invalid("Only " + Qty.text(staged) + " of material " + material + " is staged in issue bin " + code + " of " + plant + "/" + sloc + "; " + Qty.text(qtyMilli)
                    + " is needed. Create and confirm pick tasks first (Warehouse, Picking).");
        }
        adjust(material, plant, sloc, code, -qtyMilli, actor);
    }

    // ---- picking -----------------------------------------------------------------------------------------------------------------------------------

    public record PickLine(String fromBin, long qtyMilli, String strategy) {}

    /** Which bins would be picked for a quantity (nothing is written). Strategy comes from each bin's storage type: FIFO (earliest putaway first) or LARGEST_FIRST. */
    public List<PickLine> planPick(String plant, String sloc, String material, long qtyMilli) {
        if (qtyMilli <= 0) throw new PlatformException.Invalid("Quantity must be greater than zero.");
        List<BinStockRow> candidates = new ArrayList<>();
        for (BinStockRow r : binStock(plant, sloc, material)) if ("STORAGE".equals(r.role()) && r.availableMilli() > 0) {
            Doc b = bin(plant, sloc, r.bin()).orElse(null);
            if (b != null && "ACTIVE".equals(b.status()) && (w4 == null || !w4.removalBlocked(b))) candidates.add(r);
        }
        Map<String, String> strategy = new LinkedHashMap<>();
        for (BinStockRow r : candidates) {
            Doc st = bin(plant, sloc, r.bin()).map(this::storageType).orElse(null);
            strategy.put(r.bin(), st == null || Data.str(st.data(), "pickStrategy") == null ? "FIFO" : Data.str(st.data(), "pickStrategy"));
        }
        candidates.sort((a, b) -> {
            boolean largest = "LARGEST_FIRST".equals(strategy.get(a.bin())) && "LARGEST_FIRST".equals(strategy.get(b.bin()));
            boolean path = "PICK_PATH".equals(strategy.get(a.bin())) && "PICK_PATH".equals(strategy.get(b.bin()));
            int c = path ? Long.compare(seqOf(bin(plant, sloc, a.bin()).orElseThrow()), seqOf(bin(plant, sloc, b.bin()).orElseThrow()))
                    : largest ? Long.compare(b.availableMilli(), a.availableMilli()) : a.since().compareTo(b.since());
            String rule = w4 == null ? null : w4.removalRule(material);
            if (rule != null) c = "LIFO".equals(rule) ? b.since().compareTo(a.since()) : "SMALLEST_FIRST".equals(rule) ? Long.compare(a.availableMilli(), b.availableMilli()) : a.since().compareTo(b.since());
            return c != 0 ? c : a.bin().compareTo(b.bin());
        });
        List<PickLine> out = new ArrayList<>();
        long left = qtyMilli;
        for (BinStockRow r : candidates) {
            if (left <= 0) break;
            long take = Math.min(left, r.availableMilli());
            out.add(new PickLine(r.bin(), take, strategy.get(r.bin())));
            left -= take;
        }
        if (left > 0) throw new PlatformException.Invalid("Only " + Qty.text(qtyMilli - left) + " of material " + material + " is available in the storage bins of " + plant + "/" + sloc + "; " + Qty.text(qtyMilli) + " requested.");
        return out;
    }

    public List<Doc> createPickTasks(String plant, String sloc, String material, long qtyMilli, String reference, Principal by) {
        List<PickLine> plan = planPick(plant, sloc, material, qtyMilli);
        String issue = Data.str(zone(plant, sloc, "ISSUING").data(), "binCode");
        List<Doc> out = new ArrayList<>();
        for (PickLine l : plan) out.add(newTask("PICK", plant, sloc, material, l.qtyMilli(), l.fromBin(), issue, reference, by.username()));
        return out;
    }

    @Override
    public List<String> pickTasks(String plant, String sloc, String material, long qtyMilli, String reference, String actor) {
        String issue = Data.str(zone(plant, sloc, "ISSUING").data(), "binCode");
        List<String> out = new ArrayList<>();
        for (PickLine l : planPick(plant, sloc, material, qtyMilli)) out.add(newTask("PICK", plant, sloc, material, l.qtyMilli(), l.fromBin(), issue, reference, actor).number());
        return out;
    }
}
