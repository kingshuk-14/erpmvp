package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.RfidReaderAdapter;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Scan-driven warehouse processes (WM-002). A scanner or phone sends scan events into an OPEN scan session; each event carries a client reference so a replay after a dropped connection
 * is applied once. INBOUND: item + destination bin confirms the open putaway tasks of that material (directed putaway by scan; the bin may differ from the suggestion and the normal task
 * rules apply: capacity, blocked bin, fixed material). OUTBOUND: item + source bin confirms the open pick (or cross-dock) tasks for that bin, so a wrong bin or a wrong item is refused.
 * COUNT: item + bin adds to the counted quantity (an RFID batch replaces it); closing the session computes variances ({@link ScanCore}). Stock only moves through confirmed tasks, as
 * everywhere else in WM. Every refusal is recorded on the session with its reason.
 */
@Service
public class ScanService {
    public record Event(String clientRef, String code, String bin, String qty, String source, String at, List<String> epcs) {}

    private static final int MAX_EVENTS = 500, MAX_EPCS = 5000;

    private final ScanCore core;
    private final WarehouseService wm;
    private final DocEngine engine;
    private final AuditLog audit;
    private final Clock clock;
    private final List<RfidReaderAdapter> readers;

    public ScanService(ScanCore core, WarehouseService wm, DocEngine engine, AuditLog audit, Clock clock, List<RfidReaderAdapter> readers) {
        this.core = core; this.wm = wm; this.engine = engine; this.audit = audit; this.clock = clock; this.readers = readers;
    }

    private ScanEventTx eventTx;

    /** Optional: without it (plain unit tests) an event runs in the caller's transaction. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEventTx(ScanEventTx eventTx) { this.eventTx = eventTx; }

    private <T> T inEventTx(java.util.function.Supplier<T> work) { return eventTx == null ? work.get() : eventTx.run(work); }

    private RecordStore store() { return core.store(); }

    // Transactional as a whole: the row lock on the scan session (findForUpdate) serialises concurrent submissions of one session and is only a lock inside a transaction. Each event is applied in a transaction of
    // its own (ScanEventTx, REQUIRES_NEW), so a refused event rolls back only itself and is recorded on the session instead of marking this transaction rollback-only.
    @org.springframework.transaction.annotation.Transactional
    public List<Map<String, Object>> submit(String sessionNumber, List<Event> events, Principal by) {
        if (events == null || events.isEmpty()) throw new PlatformException.Invalid("No scan events.");
        if (events.size() > MAX_EVENTS) throw new PlatformException.Invalid("At most " + MAX_EVENTS + " events per request.");
        Doc s = store().findForUpdate(WmDocTypes.SCANSESSION, sessionNumber).orElseThrow(() -> new PlatformException.NotFound("Scan session " + sessionNumber + " not found."));
        if (!by.canAccess(Principal.SCOPE_PLANT, Data.str(s.data(), "plant"))) throw new PlatformException.Forbidden("You have no access to plant " + Data.str(s.data(), "plant") + ".");
        if (!"OPEN".equals(s.status())) throw new PlatformException.Conflict("Scan session " + sessionNumber + " is " + s.status() + "; scans are accepted only while it is OPEN.");
        Map<String, Object> data = new LinkedHashMap<>(s.data());
        List<Map<String, Object>> log = ScanCore.list(data, "events");
        List<Map<String, Object>> counts = ScanCore.list(data, "counts");
        Set<String> bins = new LinkedHashSet<>();
        if (data.get("binsTouched") instanceof List<?> l) for (Object o : l) bins.add(String.valueOf(o));
        Set<String> serials = new LinkedHashSet<>();
        for (Map<String, Object> e : log) if ("APPLIED".equals(e.get("result")) && e.get("serial") != null) serials.add(e.get("material") + "|" + e.get("serial"));
        String process = Data.str(data, "process"), plant = Data.str(data, "plant"), sloc = Data.str(data, "storageLocation"), reference = Data.str(data, "reference");
        boolean blind = Data.bool(data, "blind");
        List<Map<String, Object>> results = new ArrayList<>();
        for (Event ev : events) {
            Map<String, Object> r = new LinkedHashMap<>();
            String ref = ev.clientRef() == null ? "" : ev.clientRef().trim();
            r.put("clientRef", ref);
            if (!ref.matches("[A-Za-z0-9\\-_.:]{8,64}")) { r.put("status", "REJECTED"); r.put("message", "clientRef must be 8-64 characters (letters, digits, - _ . :)."); results.add(r); continue; }
            if (log.stream().anyMatch(e -> ref.equals(e.get("ref")))) { r.put("status", "DUPLICATE"); r.put("message", "Already received; not applied again."); results.add(r); continue; }
            Map<String, Object> entry = new LinkedHashMap<>(Data.mapOf("ref", ref, "at", ev.at() == null ? Instant.now(clock).toString() : ev.at(), "source", ev.source() == null ? "SCANNER" : ev.source(), "receivedAt", Instant.now(clock).toString()));
            try {
                List<ScanCore.Item> items = new ArrayList<>();
                List<String> notes = new ArrayList<>();
                inEventTx(() -> {
                    String bin = ScanCore.binCode(ev.bin());
                    if (!bin.matches("[A-Z0-9][A-Z0-9\\-]{0,19}")) throw new PlatformException.Invalid("Scan a bin label (bin code of 1-20 characters).");
                    Doc binDoc = wm.bin(plant, sloc, bin).orElseThrow(() -> new PlatformException.Invalid("Bin " + bin + " does not exist in " + plant + "/" + sloc + "."));
                    entry.put("bin", bin);
                    boolean batchRead = ev.epcs() != null && !ev.epcs().isEmpty();
                    if (batchRead) {
                        if (ev.epcs().size() > MAX_EPCS) throw new PlatformException.Invalid("At most " + MAX_EPCS + " tags per batch.");
                        Map<String, Long> perMaterial = new LinkedHashMap<>();
                        Set<String> seen = new LinkedHashSet<>();
                        List<String> unreadable = new ArrayList<>();
                        for (String epc : ev.epcs()) {
                            if (!seen.add(epc == null ? "" : epc.trim().toUpperCase(java.util.Locale.ROOT))) continue;   // the same tag read again in a batch counts once
                            try { ScanCore.Item i = core.resolveTag(epc); perMaterial.merge(i.material(), i.qtyMilli(), Long::sum); } catch (PlatformException.Invalid x) { unreadable.add(x.getMessage()); }
                        }
                        for (Map.Entry<String, Long> m : perMaterial.entrySet()) items.add(ScanCore.Item.of(m.getKey(), m.getValue(), "RFID"));
                        entry.put("tags", seen.size()); entry.put("unreadable", unreadable.size());
                        if (items.isEmpty()) throw new PlatformException.Invalid("No readable tag in the batch" + (unreadable.isEmpty() ? "." : ": " + unreadable.get(0)));
                    } else {
                        ScanCore.Item i = core.resolve(ev.code());
                        long q = ev.qty() == null || ev.qty().isBlank() ? i.qtyMilli() : Math.multiplyExact(Qty.milli(ev.qty()), i.unitMilli()) / 1000;
                        if (q <= 0) throw new PlatformException.Invalid("Quantity must be greater than zero.");
                        if (i.serial() != null && !serials.add(i.material() + "|" + i.serial())) throw new PlatformException.Invalid("Serial " + i.serial() + " of material " + i.material() + " was already scanned in this session.");
                        items.add(new ScanCore.Item(i.material(), q, 1, i.gtin14(), i.batch(), i.serial(), i.expiry(), i.how()));
                        if (i.serial() != null) entry.put("serial", i.serial());
                        if (i.batch() != null) entry.put("batch", i.batch());
                    }
                    for (ScanCore.Item i : items) {
                        entry.put("material", i.material()); entry.put("qty", Qty.of(i.qtyMilli()));
                        switch (process) {
                            case "INBOUND" -> notes.add(inbound(plant, sloc, reference, i, bin, by));
                            case "OUTBOUND" -> notes.add(outbound(plant, sloc, reference, i, bin, by));
                            default -> notes.add(count(counts, bins, binDoc, i, bin, batchRead, blind));
                        }
                    }
                    if (items.size() > 1) entry.put("material", String.join(",", items.stream().map(ScanCore.Item::material).toList()));
                    return null;
                });
                entry.put("result", "APPLIED"); entry.put("message", String.join(" ", notes));
                r.put("status", "APPLIED"); r.put("message", entry.get("message")); r.put("material", entry.get("material"));
            } catch (PlatformException.Invalid | PlatformException.Conflict | PlatformException.NotFound | IllegalArgumentException | ArithmeticException x) {
                entry.put("result", "REJECTED"); entry.put("message", x.getMessage());
                r.put("status", "REJECTED"); r.put("message", x.getMessage());
            }
            log.add(entry);
            results.add(r);
        }
        data.put("events", log); data.put("counts", counts); data.put("binsTouched", new ArrayList<>(bins));
        if (!store().update(new Doc(s.id(), s.kind(), s.number(), s.companyCode(), s.status(), null, null, null, 0, data, s.createdBy(), s.createdAt(), by.username(), Instant.now(clock).truncatedTo(ChronoUnit.MICROS), s.version()))) {
            throw new PlatformException.Conflict("Scan session " + sessionNumber + " was changed concurrently; send the events again (events already applied are recognised by their client reference).");
        }
        audit.record(AuditEvent.of(by.username(), "wm", "SCANS_SUBMITTED", "WM_SCANSESSION", sessionNumber).withDetail(events.size() + " events, " + results.stream().filter(x -> "REJECTED".equals(x.get("status"))).count() + " refused"));
        return results;
    }

    private String inbound(String plant, String sloc, String reference, ScanCore.Item i, String bin, Principal by) {
        List<Doc> tasks = openTasks(plant, sloc, i.material(), Set.of("PUTAWAY"), null, reference);
        return confirmPrefix(tasks, i.qtyMilli(), "putaway", i.material(), Map.of("toBin", bin), by);
    }

    private String outbound(String plant, String sloc, String reference, ScanCore.Item i, String bin, Principal by) {
        List<Doc> tasks = openTasks(plant, sloc, i.material(), Set.of("PICK", "CROSSDOCK"), bin, reference);
        if (tasks.isEmpty() && !openTasks(plant, sloc, i.material(), Set.of("PICK", "CROSSDOCK"), null, reference).isEmpty()) {
            throw new PlatformException.Invalid("Wrong bin: material " + i.material() + " is to be picked from " + String.join(", ", openTasks(plant, sloc, i.material(), Set.of("PICK", "CROSSDOCK"), null, reference).stream().map(t -> Data.str(t.data(), "fromBin")).distinct().toList()) + ", not " + bin + ".");
        }
        return confirmPrefix(tasks, i.qtyMilli(), "pick", i.material(), Map.of(), by);
    }

    private List<Doc> openTasks(String plant, String sloc, String material, Set<String> types, String fromBin, String reference) {
        List<Doc> out = new ArrayList<>();
        for (Doc t : store().list(RecordStore.Query.of(WmDocTypes.TASK).status("OPEN").data("loc", plant + "|" + sloc).limit(5000))) {
            if (!types.contains(Data.str(t.data(), "taskType")) || !material.equals(Data.str(t.data(), "material"))) continue;
            if (fromBin != null && !fromBin.equals(Data.str(t.data(), "fromBin"))) continue;
            if (reference != null && !reference.equals(Data.str(t.data(), "reference"))) continue;
            out.add(t);
        }
        out.sort(java.util.Comparator.comparing(Doc::number));
        return out;
    }

    /** Confirms the oldest open tasks whose quantities add up exactly to the scanned quantity. */
    private String confirmPrefix(List<Doc> tasks, long qty, String what, String material, Map<String, Object> params, Principal by) {
        if (tasks.isEmpty()) throw new PlatformException.Invalid("No open " + what + " task for material " + material + " here.");
        long sum = 0;
        int n = 0;
        for (Doc t : tasks) { sum += Qty.milli(t.data(), "qty"); n++; if (sum >= qty) break; }
        if (sum != qty) throw new PlatformException.Invalid("Scanned " + Qty.text(qty) + " of " + material + " but the open " + what + " tasks are " + String.join(", ", tasks.stream().map(t -> Qty.text(Qty.milli(t.data(), "qty"))).toList()) + "; scan exactly a task quantity.");
        List<String> done = new ArrayList<>();
        for (Doc t : tasks.subList(0, n)) {
            try { engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm", params, by); done.add(t.number()); }
            catch (PlatformException.Invalid x) { throw new PlatformException.Invalid((done.isEmpty() ? "" : "Confirmed " + String.join(", ", done) + " before: ") + x.getMessage()); }
        }
        return "Confirmed " + what + " task" + (done.size() > 1 ? "s " : " ") + String.join(", ", done) + ".";
    }

    private String count(List<Map<String, Object>> counts, Set<String> bins, Doc binDoc, ScanCore.Item i, String bin, boolean replace, boolean blind) {
        if (!"STORAGE".equals(wm.role(binDoc))) throw new PlatformException.Invalid("Only storage bins are counted; " + bin + " is a " + wm.role(binDoc).toLowerCase() + " bin.");
        bins.add(bin);
        Map<String, Object> row = counts.stream().filter(c -> bin.equals(c.get("bin")) && i.material().equals(c.get("material"))).findFirst().orElse(null);
        if (row == null) { row = new LinkedHashMap<>(Data.mapOf("bin", bin, "material", i.material(), "countedMilli", 0L)); counts.add(row); }
        long next = replace ? i.qtyMilli() : Data.lng(row, "countedMilli") + i.qtyMilli();
        row.put("countedMilli", next);
        return "Counted " + Qty.text(next) + " of " + i.material() + " in " + bin + (blind ? "." : " (book " + Qty.text(bookQty(binDoc, i.material())) + ").");
    }

    private long bookQty(Doc binDoc, String material) {
        return wm.binStock(Data.str(binDoc.data(), "plant"), Data.str(binDoc.data(), "storageLocation"), material).stream().filter(r -> r.bin().equals(Data.str(binDoc.data(), "binCode"))).mapToLong(WarehouseService.BinStockRow::qtyMilli).sum();
    }

    /** Reads a batch from the configured reader adapter (stub: simulated tags) and returns the EPCs, ready to send as an event. */
    public List<RfidReaderAdapter.Read> readRfid(String readerId, String zone, List<RfidReaderAdapter.Simulated> simulated) {
        RfidReaderAdapter a = readers.stream().filter(r -> r.id().equalsIgnoreCase(readerId == null || readerId.isBlank() ? "STUB" : readerId)).findFirst()
                .orElseThrow(() -> new PlatformException.Invalid("No RFID reader adapter '" + readerId + "' is installed (available: " + String.join(", ", readers.stream().map(RfidReaderAdapter::id).toList()) + ")."));
        try { return a.readBatch(zone, simulated); } catch (IllegalArgumentException x) { throw new PlatformException.Invalid(x.getMessage()); }
    }
}
