package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Batch and serial-number traceability (MM-005). Batch stock is kept per (material, plant, storage location, batch) next to the plain location stock, serial
 * numbers one record each. Quantity and value stay in the StockService; this class only knows what is in which batch and which serial is where.
 */
final class Tracking {
    static final String BATCHSTOCK = "BATCHSTOCK", SERIAL = "SERIAL";
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._/-]{0,29}$");

    /** What a document line says about traceability: a batch (with optional expiry) or serial numbers. */
    record Track(String batch, String expiry, List<String> serials) {
        static final Track NONE = new Track(null, null, List.of());
        boolean empty() { return batch == null && serials.isEmpty(); }

        static Track of(Map<String, Object> line) {
            String sn = Data.str(line, "serials");
            List<String> list = new ArrayList<>();
            if (sn != null) for (String s : sn.split("[,;\\s]+")) if (!s.isBlank()) list.add(s.trim());
            return new Track(Data.str(line, "batch"), Data.str(line, "expiryDate"), list);
        }
    }

    /** One slice of a movement: a batch quantity and/or the serial numbers moved. */
    record Alloc(String batch, String expiry, long qtyMilli, List<String> serials) {}

    private final Supplier<RecordStore> store;
    private final ConfigApi config;
    private final Clock clock;

    Tracking(Supplier<RecordStore> store, ConfigApi config, Clock clock) {
        this.store = store;
        this.config = config;
        this.clock = clock;
    }

    private LocalDate today() { return LocalDate.ofInstant(Instant.now(clock), ZoneOffset.UTC); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    static String batchKey(String m, String p, String s, String b) { return m + "|" + p + "|" + s + "|" + b; }

    static String serialKey(String m, String serial) { return m + "|" + serial; }

    private static void notManaged(String mode, String material, Track t) {
        if (!"NONE".equals(mode) && t != null) return;
        if (t != null && !t.empty()) throw new PlatformException.Invalid("Material " + material + " is not batch or serial managed; leave the batch and serial numbers empty (or set the traceability on its valuation setup).");
    }

    // ---- inbound --------------------------------------------------------------------------------------------------------------------------------

    /** Records a receipt into stock. Returns the allocations written (for the material document). */
    List<Alloc> in(String mode, String material, String plant, String sloc, long qty, Track track, Integer shelfLifeDays, String source, String actor) {
        final Track t = track == null ? Track.NONE : track;
        if ("NONE".equals(mode)) { notManaged(mode, material, t); return List.of(); }
        if ("BATCH".equals(mode)) {
            if (!t.serials().isEmpty()) throw new PlatformException.Invalid("Material " + material + " is batch managed; serial numbers are not accepted.");
            String b = t.batch();
            if (b == null) throw new PlatformException.Invalid("Material " + material + " is batch managed; a batch number is required.");
            if (!CODE.matcher(b).matches()) throw new PlatformException.Invalid("Batch '" + b + "' is not valid (letters, digits, . _ / -, at most 30 characters).");
            String expiry = t.expiry();
            if (expiry != null) { try { LocalDate.parse(expiry); } catch (RuntimeException e) { throw new PlatformException.Invalid("Batch expiry '" + expiry + "' is not a date (yyyy-mm-dd)."); } }
            else if (shelfLifeDays != null && shelfLifeDays > 0) expiry = today().plusDays(shelfLifeDays).toString();
            Doc r = store.get().getOrCreateForUpdate(new Doc(0, BATCHSTOCK, batchKey(material, plant, sloc, b), null, "ACTIVE", null, null, null, 0,
                    Data.mapOf("material", material, "plant", plant, "storageLocation", sloc, "batch", b, "qtyMilli", 0L, "expiryDate", expiry, "receivedOn", today().toString(), "source", source), actor, now(), actor, now(), 0));
            Map<String, Object> m = new LinkedHashMap<>(r.data());
            String prev = Data.str(r.data(), "expiryDate");
            if (Data.lng(r.data(), "qtyMilli") > 0 && expiry != null && prev != null && !prev.equals(expiry)) throw new PlatformException.Invalid("Batch " + b + " of " + material + " already holds stock with expiry " + prev + "; a receipt cannot give it expiry " + expiry + ".");
            if (prev == null && expiry != null) m.put("expiryDate", expiry);
            m.put("qtyMilli", Data.lng(r.data(), "qtyMilli") + qty);
            save(r, m, actor);
            return List.of(new Alloc(b, Data.str(m, "expiryDate"), qty, List.of()));
        }
        // SERIAL
        if (t.batch() != null) throw new PlatformException.Invalid("Material " + material + " is serial managed; a batch number is not accepted.");
        if (qty % 1000 != 0) throw new PlatformException.Invalid("Material " + material + " is serial managed; the quantity must be a whole number.");
        long units = qty / 1000;
        if (t.serials().size() != units) throw new PlatformException.Invalid("Material " + material + ": " + units + " unit(s) received but " + t.serials().size() + " serial number(s) given.");
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String s : t.serials()) {
            if (!CODE.matcher(s).matches()) throw new PlatformException.Invalid("Serial number '" + s + "' is not valid (letters, digits, . _ / -, at most 30 characters).");
            if (!seen.add(s)) throw new PlatformException.Invalid("Serial number " + s + " is listed twice.");
        }
        for (String s : t.serials()) {
            Doc r = store.get().getOrCreateForUpdate(new Doc(0, SERIAL, serialKey(material, s), null, "NEW", null, null, null, 0,
                    Data.mapOf("material", material, "serial", s, "plant", plant, "storageLocation", sloc, "status", "NEW", "receivedOn", today().toString(), "source", source), actor, now(), actor, now(), 0));
            String st = Data.str(r.data(), "status");
            if ("IN_STOCK".equals(st)) throw new PlatformException.Invalid("Serial number " + s + " of " + material + " is already in stock at " + Data.str(r.data(), "plant") + "/" + Data.str(r.data(), "storageLocation") + ".");
            Map<String, Object> m = new LinkedHashMap<>(r.data());
            m.put("status", "IN_STOCK"); m.put("plant", plant); m.put("storageLocation", sloc); m.put("lastSource", source); m.put("lastMovedOn", today().toString());
            saveWithStatus(r, m, "IN_STOCK", actor);
        }
        return List.of(new Alloc(null, null, qty, List.copyOf(t.serials())));
    }

    /** Receipt of a transfer or a return: the allocations of an earlier issue go back in (batches keep their expiry). */
    void inAlloc(String mode, String material, String plant, String sloc, List<Alloc> allocs, String source, String actor) {
        for (Alloc a : allocs) in(mode, material, plant, sloc, a.qtyMilli(), new Track(a.batch(), a.expiry(), a.serials()), null, source, actor);
    }

    // ---- outbound -------------------------------------------------------------------------------------------------------------------------------

    /** Takes quantity out of stock: the named batch or serials, or (none named) the earliest-expiring non-expired batches / the oldest serial numbers. */
    List<Alloc> out(String mode, String material, String plant, String sloc, long qty, Track track, String source, String actor) {
        final Track t = track == null ? Track.NONE : track;
        if ("NONE".equals(mode)) { notManaged(mode, material, t); return List.of(); }
        if ("BATCH".equals(mode)) {
            if (!t.serials().isEmpty()) throw new PlatformException.Invalid("Material " + material + " is batch managed; serial numbers are not accepted.");
            List<Alloc> out = new ArrayList<>();
            boolean expiredOk = config.bool(MmConfigKeys.ALLOW_EXPIRED, null);
            if (t.batch() != null) {
                Doc r = store.get().findForUpdate(BATCHSTOCK, batchKey(material, plant, sloc, t.batch())).orElseThrow(() -> new PlatformException.Invalid("Batch " + t.batch() + " of " + material + " is not in " + plant + "/" + sloc + "."));
                long have = Data.lng(r.data(), "qtyMilli");
                if (have < qty) throw new PlatformException.Invalid("Batch " + t.batch() + " of " + material + " holds only " + Qty.text(have) + " in " + plant + "/" + sloc + "; cannot take " + Qty.text(qty) + ".");
                String exp = Data.str(r.data(), "expiryDate");
                if (exp != null && LocalDate.parse(exp).isBefore(today()) && !expiredOk) throw new PlatformException.Invalid("Batch " + t.batch() + " of " + material + " expired on " + exp + "; it cannot be issued (config " + MmConfigKeys.ALLOW_EXPIRED + ").");
                take(r, qty, actor);
                return List.of(new Alloc(t.batch(), exp, qty, List.of()));
            }
            List<Doc> rows = new ArrayList<>();
            for (Doc r : store.get().list(RecordStore.Query.of(BATCHSTOCK).data("material", material).limit(100000))) {
                if (!plant.equals(Data.str(r.data(), "plant")) || !sloc.equals(Data.str(r.data(), "storageLocation")) || Data.lng(r.data(), "qtyMilli") <= 0) continue;
                String exp = Data.str(r.data(), "expiryDate");
                if (exp != null && LocalDate.parse(exp).isBefore(today()) && !expiredOk) continue;
                rows.add(r);
            }
            rows.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "expiryDate") == null ? "9999-12-31" : Data.str(r.data(), "expiryDate")).thenComparing(r -> Data.str(r.data(), "receivedOn")).thenComparing(r -> Data.str(r.data(), "batch")));
            long avail = 0;
            for (Doc r : rows) avail += Data.lng(r.data(), "qtyMilli");
            if (avail < qty) throw new PlatformException.Invalid("Material " + material + " has only " + Qty.text(avail) + " in non-expired batches in " + plant + "/" + sloc + "; cannot take " + Qty.text(qty) + ".");
            long need = qty;
            for (Doc r : rows) {
                if (need == 0) break;
                Doc locked = store.get().findForUpdate(BATCHSTOCK, r.number()).orElseThrow();
                long take = Math.min(need, Data.lng(locked.data(), "qtyMilli"));
                take(locked, take, actor);
                out.add(new Alloc(Data.str(locked.data(), "batch"), Data.str(locked.data(), "expiryDate"), take, List.of()));
                need -= take;
            }
            return out;
        }
        // SERIAL
        if (t.batch() != null) throw new PlatformException.Invalid("Material " + material + " is serial managed; a batch number is not accepted.");
        if (qty % 1000 != 0) throw new PlatformException.Invalid("Material " + material + " is serial managed; the quantity must be a whole number.");
        long units = qty / 1000;
        List<String> chosen = new ArrayList<>();
        if (!t.serials().isEmpty()) {
            if (t.serials().size() != units) throw new PlatformException.Invalid("Material " + material + ": " + units + " unit(s) leave stock but " + t.serials().size() + " serial number(s) given.");
            chosen.addAll(t.serials());
        } else {
            List<Doc> rows = new ArrayList<>();
            for (Doc r : store.get().list(RecordStore.Query.of(SERIAL).data("material", material).limit(100000))) {
                if ("IN_STOCK".equals(Data.str(r.data(), "status")) && plant.equals(Data.str(r.data(), "plant")) && sloc.equals(Data.str(r.data(), "storageLocation"))) rows.add(r);
            }
            rows.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "receivedOn")).thenComparing(r -> Data.str(r.data(), "serial")));
            if (rows.size() < units) throw new PlatformException.Invalid("Material " + material + " has only " + rows.size() + " serial number(s) in stock in " + plant + "/" + sloc + "; cannot take " + units + ".");
            for (int i = 0; i < units; i++) chosen.add(Data.str(rows.get(i).data(), "serial"));
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String s : chosen) {
            if (!seen.add(s)) throw new PlatformException.Invalid("Serial number " + s + " is listed twice.");
            Doc r = store.get().findForUpdate(SERIAL, serialKey(material, s)).orElseThrow(() -> new PlatformException.Invalid("Serial number " + s + " of " + material + " is unknown."));
            if (!"IN_STOCK".equals(Data.str(r.data(), "status")) || !plant.equals(Data.str(r.data(), "plant")) || !sloc.equals(Data.str(r.data(), "storageLocation"))) {
                throw new PlatformException.Invalid("Serial number " + s + " of " + material + " is not in stock in " + plant + "/" + sloc + " (status " + Data.str(r.data(), "status") + ").");
            }
            Map<String, Object> m = new LinkedHashMap<>(r.data());
            m.put("status", "OUT"); m.put("lastSource", source); m.put("lastMovedOn", today().toString());
            saveWithStatus(r, m, "OUT", actor);
        }
        return List.of(new Alloc(null, null, qty, List.copyOf(chosen)));
    }

    /** Takes a receipt back: the batch quantity or the serial numbers must still be where the receipt put them. */
    void reverseIn(String mode, String material, String plant, String sloc, long qty, Track t, String source, String actor) {
        if ("NONE".equals(mode)) return;
        if ("BATCH".equals(mode)) {
            String b = t.batch();
            Doc r = store.get().findForUpdate(BATCHSTOCK, batchKey(material, plant, sloc, b)).orElseThrow(() -> new PlatformException.Invalid("Batch " + b + " of " + material + " is not in " + plant + "/" + sloc + "; the receipt cannot be reversed."));
            if (Data.lng(r.data(), "qtyMilli") < qty) throw new PlatformException.Invalid("Only " + Qty.text(Data.lng(r.data(), "qtyMilli")) + " of batch " + b + " of " + material + " is left; the receipt of " + Qty.text(qty) + " cannot be reversed.");
            take(r, qty, actor);
            return;
        }
        for (String s : t.serials()) {
            Doc r = store.get().findForUpdate(SERIAL, serialKey(material, s)).orElseThrow();
            if (!"IN_STOCK".equals(Data.str(r.data(), "status")) || !sloc.equals(Data.str(r.data(), "storageLocation"))) throw new PlatformException.Invalid("Serial number " + s + " of " + material + " has left stock (" + Data.str(r.data(), "status") + "); the receipt cannot be reversed.");
            Map<String, Object> m = new LinkedHashMap<>(r.data());
            m.put("status", "REVERSED"); m.put("lastSource", source); m.put("lastMovedOn", today().toString());
            saveWithStatus(r, m, "REVERSED", actor);
        }
    }

    // ---- queries --------------------------------------------------------------------------------------------------------------------------------

    List<Doc> batches(String material, String plant, boolean includeEmpty) {
        List<Doc> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(BATCHSTOCK).limit(100000);
        if (material != null) q = q.data("material", material);
        for (Doc r : store.get().list(q)) {
            if (plant != null && !plant.equals(Data.str(r.data(), "plant"))) continue;
            if (!includeEmpty && Data.lng(r.data(), "qtyMilli") <= 0) continue;
            out.add(r);
        }
        out.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "material")).thenComparing(r -> Data.str(r.data(), "expiryDate") == null ? "9999-12-31" : Data.str(r.data(), "expiryDate")).thenComparing(r -> Data.str(r.data(), "batch")));
        return out;
    }

    List<Doc> serials(String material, String status) {
        List<Doc> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(SERIAL).limit(100000);
        if (material != null) q = q.data("material", material);
        for (Doc r : store.get().list(q)) if (status == null || status.equals(Data.str(r.data(), "status"))) out.add(r);
        out.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "material")).thenComparing(r -> Data.str(r.data(), "serial")));
        return out;
    }

    // ---- internals ------------------------------------------------------------------------------------------------------------------------------

    private void take(Doc r, long qty, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(r.data());
        m.put("qtyMilli", Data.lng(r.data(), "qtyMilli") - qty);
        save(r, m, actor);
    }

    private void save(Doc r, Map<String, Object> m, String actor) { saveWithStatus(r, m, r.status(), actor); }

    private void saveWithStatus(Doc r, Map<String, Object> m, String status, String actor) {
        if (!store.get().update(new Doc(r.id(), r.kind(), r.number(), r.companyCode(), status, r.partnerId(), r.docDate(), r.currency(), r.amount(), m, r.createdBy(), r.createdAt(), actor, now(), r.version()))) {
            throw new PlatformException.Conflict("Batch or serial record " + r.number() + " was changed concurrently; retry.");
        }
    }
}
