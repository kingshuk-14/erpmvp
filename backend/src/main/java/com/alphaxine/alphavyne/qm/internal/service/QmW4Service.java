package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Gap wave 4 quality rules (PPQM): master characteristics and methods copied into plan lines, product families, catalog codes, defect records, usage decision codes and score,
 * batch status, notification types and items, and the read-only analyses (defect Pareto, characteristic history and capability). Every behaviour sits behind a default-off key
 * of {@link QmConfig.Keys}; with the keys off a document is stored exactly as before. Stateless.
 */
@Service
public class QmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public QmW4Service(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    RecordStore store() { return stores.of("qm"); }

    boolean on(String key) { return config.bool(key, null); }

    void requireOn(String key, String what) {
        if (!on(key)) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ").");
    }

    private Optional<Doc> activeRef(String kind, String code) {
        return store().find("ref." + kind, code).filter(d -> "ACTIVE".equals(d.status()));
    }

    /** An active catalog entry of the given type, or a refusal. */
    Doc catalogEntry(String type, String code, String what) {
        Doc c = activeRef(QmDocTypes.CATALOG, code).orElseThrow(() -> new PlatformException.Invalid(what + " " + code + " is not an active catalog code."));
        if (!type.equals(Data.str(c.data(), "catalogType"))) throw new PlatformException.Invalid(what + " " + code + " is a " + Data.str(c.data(), "catalogType") + " code, not a " + type + " code.");
        return c;
    }

    // ---- plans: master characteristics, methods, operations, families --------------------------------------------------------------------

    /** Applies master characteristics to the plan lines and checks the family. Returns the document unchanged when no wave 4 field is used. */
    public Doc planCheck(Doc d) {
        List<Map<String, Object>> lines = Data.lines(d.data());
        boolean lineFields = lines.stream().anyMatch(l -> l.get("master") != null || l.get("operation") != null || l.get("workCentre") != null || l.get("method") != null);
        String family = Data.str(d.data(), "family");
        if (!lineFields && family == null) return d;
        if (lineFields) requireOn(QmConfig.Keys.MASTCHAR, "Master characteristics, methods and inspection operations on plan lines");
        if (family != null) {
            requireOn(QmConfig.Keys.PLAN_GROUP, "A product family on an inspection plan");
            String m = Data.str(d.data(), "material");
            boolean member = store().list(RecordStore.Query.of("ref." + QmDocTypes.FAMILY_ITEM).status("ACTIVE").limit(10000)).stream()
                    .anyMatch(i -> family.equals(Data.str(i.data(), "family")) && m.equals(Data.str(i.data(), "material")));
            if (!member) throw new PlatformException.Invalid("Material " + m + " is not assigned to product family " + family + "; the plan's own material must belong to the family.");
        }
        if (!lineFields) return d;
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            String mc = Data.str(l, "master");
            if (mc != null) {
                Doc master = activeRef(QmDocTypes.MASTERCHAR, mc).orElseThrow(() -> new PlatformException.Invalid("Master characteristic " + mc + " is not active."));
                Map<String, Object> md = master.data();
                l.put("characteristic", Data.str(md, "name")); l.put("type", Data.str(md, "type"));
                if (md.get("lower") != null) l.put("lower", md.get("lower")); else l.remove("lower");
                if (md.get("upper") != null) l.put("upper", md.get("upper")); else l.remove("upper");
                if (Data.str(md, "unit") != null) l.put("unit", Data.str(md, "unit")); else l.remove("unit");
                if (l.get("method") == null && Data.str(md, "method") != null) l.put("method", Data.str(md, "method"));
                l.put("masterRevision", md.get("revision") == null ? 0L : Data.lng(md, "revision"));
            }
            String method = Data.str(l, "method");
            if (method != null) {
                Doc me = activeRef(QmDocTypes.METHOD, method).orElseThrow(() -> new PlatformException.Invalid("Inspection method " + method + " is not active."));
                if (Data.str(me.data(), "instruction") != null) l.put("instruction", Data.str(me.data(), "instruction"));
            }
            if (l.get("operation") != null && Data.lng(l, "operation") <= 0) throw new PlatformException.Invalid("Line " + i + ": the inspection operation number must be positive.");
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
        return d.withData(m);
    }

    /** Plans whose copy of a master characteristic is older than the master (the master's revision was raised). */
    public List<Map<String, Object>> masterWhereUsed(String code) {
        Doc master = activeRef(QmDocTypes.MASTERCHAR, code).orElseThrow(() -> new PlatformException.NotFound("Master characteristic " + code + " not found or not active."));
        long rev = master.data().get("revision") == null ? 0 : Data.lng(master.data(), "revision");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(QmDocTypes.PLAN).limit(20000)))
            for (Map<String, Object> l : Data.lines(p.data()))
                if (code.equals(Data.str(l, "master"))) {
                    long have = l.get("masterRevision") == null ? 0 : Data.lng(l, "masterRevision");
                    out.add(Data.mapOf("plan", p.number(), "status", p.status(), "material", Data.str(p.data(), "material"), "line", Data.lng(l, "lineNo"), "revisionInPlan", have, "currentRevision", rev, "outdated", have < rev));
                }
        return out;
    }

    /** A ready plan line for a master characteristic (what the plan form pastes in). */
    public Map<String, Object> lineFromMaster(String code) {
        Doc master = activeRef(QmDocTypes.MASTERCHAR, code).orElseThrow(() -> new PlatformException.NotFound("Master characteristic " + code + " not found or not active."));
        Map<String, Object> md = master.data(), l = new LinkedHashMap<>();
        l.put("master", code); l.put("characteristic", Data.str(md, "name")); l.put("type", Data.str(md, "type"));
        for (String k : new String[] {"lower", "upper", "unit", "method"}) if (md.get(k) != null) l.put(k, md.get(k));
        return l;
    }

    /** The family a material is assigned to (empty when none). */
    public Optional<String> familyOf(String material) {
        return store().list(RecordStore.Query.of("ref." + QmDocTypes.FAMILY_ITEM).status("ACTIVE").limit(10000)).stream()
                .filter(i -> material.equals(Data.str(i.data(), "material"))).map(i -> Data.str(i.data(), "family")).findFirst();
    }

    // ---- defects --------------------------------------------------------------------------------------------------------------------------

    public Doc defectBeforeSave(Doc d, String actor, boolean creating) {
        requireOn(QmConfig.Keys.DEFECTS, "Defect recording");
        if (!creating) return d;
        Doc lot = store().find(QmDocTypes.LOT, Data.str(d.data(), "lot")).orElseThrow(() -> new PlatformException.Invalid("Inspection lot not found."));
        if (!List.of("CREATED", "IN_INSPECTION").contains(lot.status())) throw new PlatformException.Conflict("Lot " + lot.number() + " is " + lot.status() + "; defects are recorded while it is open.");
        Doc code = catalogEntry("DEFECT", Data.str(d.data(), "defectCode"), "Defect code");
        if (Data.str(d.data(), "location") != null) catalogEntry("LOCATION", Data.str(d.data(), "location"), "Location code");
        if (Data.str(d.data(), "cause") != null) catalogEntry("CAUSE", Data.str(d.data(), "cause"), "Cause code");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        String cls = Data.str(d.data(), "defectClass") != null ? Data.str(d.data(), "defectClass") : Data.str(code.data(), "defectClass");
        if (cls == null) throw new PlatformException.Invalid("Defect code " + code.number() + " has no class; give the class.");
        m.put("defectClass", cls);
        if (d.data().get("qty") == null) m.put("qty", 1L);
        m.put("material", Data.str(lot.data(), "material")); m.put("plant", Data.str(lot.data(), "plant"));
        if (Data.str(lot.data(), "supplier") != null) m.put("supplier", Data.str(lot.data(), "supplier"));
        if (Data.str(lot.data(), "batch") != null) m.put("batch", Data.str(lot.data(), "batch"));
        if (Data.str(d.data(), "recordedOn") == null) m.put("recordedOn", LocalDate.now(clock).toString());
        m.put("recordedBy", actor);
        return d.withData(m);
    }

    public List<Doc> recordedDefects(String lot) {
        List<Doc> out = new ArrayList<>();
        for (Doc x : store().list(RecordStore.Query.of(QmDocTypes.DEFECT).status("RECORDED").data("lot", lot).limit(5000))) out.add(x);
        return out;
    }

    private static long qtyOf(Doc d) { return d.data().get("qty") == null ? 1 : Math.max(1, Math.round(Data.dec(d.data().get("qty")).doubleValue())); }

    public Map<String, Long> defectCounts(String lot) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String c : QmDocTypes.SEVERITIES) out.put(c, 0L);
        for (Doc x : recordedDefects(lot)) out.merge(Data.str(x.data(), "defectClass"), qtyOf(x), Long::sum);
        return out;
    }

    /** Quality score in basis points: share of passed characteristics less the supplier-score penalties per defect class (settings qm.supplier.penalty_*). */
    public long qualityScoreBp(Doc lot) {
        List<Map<String, Object>> lines = Data.lines(lot.data());
        if (lines.isEmpty()) return 0;
        long pass = lines.stream().filter(l -> "PASS".equals(Data.str(l, "verdict"))).count(), base = pass * 10_000 / lines.size();
        Map<String, Long> c = defectCounts(lot.number());
        long pen = c.get("MINOR") * config.number(QmConfig.Keys.SUP_MINOR, null) + c.get("MAJOR") * config.number(QmConfig.Keys.SUP_MAJOR, null) + c.get("CRITICAL") * config.number(QmConfig.Keys.SUP_CRITICAL, null);
        return Math.max(0, base - pen);
    }

    /** Checks a decision code and follow-up before the decision is taken; returns the catalog entry or null. */
    public Doc decisionCheck(String action, Map<String, Object> p) {
        String code = Data.str(p, "code"), follow = Data.str(p, "followUp");
        if (code == null && (follow == null || "NONE".equals(follow))) return null;
        requireOn(QmConfig.Keys.DECISION_CODES, "Usage decision codes and follow-up actions");
        if (code == null) return null;
        Doc c = catalogEntry("USAGE_DECISION", code, "Usage decision code");
        String want = action.toUpperCase(java.util.Locale.ROOT);
        if (!want.equals(Data.str(c.data(), "outcome"))) throw new PlatformException.Invalid("Usage decision code " + code + " has outcome " + Data.str(c.data(), "outcome") + ", not " + want + ".");
        return c;
    }

    public void blockAcceptOnCritical(String lot) {
        if (!on(QmConfig.Keys.DEFECT_BLOCK_ACCEPT)) return;
        long n = defectCounts(lot).get("CRITICAL");
        if (n > 0) throw new PlatformException.Invalid("Lot " + lot + " has " + n + " critical defect(s) recorded; reject it or accept it with a documented deviation.");
    }

    // ---- batch ----------------------------------------------------------------------------------------------------------------------------

    public void lotBatchCheck(Doc d) {
        if (Data.str(d.data(), "batch") != null || Data.str(d.data(), "serial") != null) requireOn(QmConfig.Keys.LOT_BATCH, "Batch and serial number on an inspection lot");
    }

    /** Batch status: every lot of the batch with its decision, the worst status, and what else refers to those lots (certificates, reports, defects). */
    public Map<String, Object> batchStatus(String batch, String material) {
        List<Object> lots = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        String worst = "UNKNOWN";
        List<String> order = List.of("UNKNOWN", "ACCEPTED", "ACCEPTED_DEVIATION", "IN_INSPECTION", "CREATED", "REJECTED");
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).data("batch", batch).limit(5000))) {
            if (material != null && !material.equals(Data.str(l.data(), "material"))) continue;
            if ("CANCELLED".equals(l.status())) continue;
            numbers.add(l.number());
            lots.add(Data.mapOf("lot", l.number(), "material", Data.str(l.data(), "material"), "plant", Data.str(l.data(), "plant"), "status", l.status(), "decisionCode", Data.str(l.data(), "decisionCode"), "qualityScoreBp", l.data().get("qualityScoreBp")));
            if (order.indexOf(l.status()) > order.indexOf(worst)) worst = l.status();
        }
        List<Object> certs = new ArrayList<>(), ncrs = new ArrayList<>(), defects = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(QmDocTypes.CERT).limit(20000))) if (numbers.contains(Data.str(c.data(), "lot"))) certs.add(Data.mapOf("certificate", c.number(), "status", c.status(), "lot", Data.str(c.data(), "lot")));
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(20000))) if (numbers.contains(Data.str(n.data(), "lot"))) ncrs.add(Data.mapOf("ncr", n.number(), "status", n.status(), "lot", Data.str(n.data(), "lot")));
        for (Doc x : store().list(RecordStore.Query.of(QmDocTypes.DEFECT).status("RECORDED").limit(20000))) if (numbers.contains(Data.str(x.data(), "lot"))) defects.add(Data.mapOf("defect", x.number(), "code", Data.str(x.data(), "defectCode"), "class", Data.str(x.data(), "defectClass"), "lot", Data.str(x.data(), "lot")));
        return Data.mapOf("batch", batch, "status", worst, "released", "ACCEPTED".equals(worst) || "ACCEPTED_DEVIATION".equals(worst), "lots", lots, "certificates", certs, "nonConformances", ncrs, "defects", defects);
    }

    // ---- notifications --------------------------------------------------------------------------------------------------------------------

    public Doc ncrBeforeSave(Doc d) {
        String type = Data.str(d.data(), "notifType");
        boolean usesFields = type != null || Data.str(d.data(), "customer") != null;
        if (usesFields) requireOn(QmConfig.Keys.NCR_TYPES, "Notification types and customer on a non-conformance report");
        if (!on(QmConfig.Keys.NCR_TYPES)) return d;
        if (type == null) type = Data.str(d.data(), "supplier") != null ? "VENDOR" : "INTERNAL";
        if ("VENDOR".equals(type) && Data.str(d.data(), "supplier") == null) throw new PlatformException.Invalid("A vendor notification names the supplier.");
        if ("CUSTOMER".equals(type) && Data.str(d.data(), "customer") == null) throw new PlatformException.Invalid("A customer complaint names the customer.");
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("notifType", type);
        return d.withData(m);
    }

    public void ncrCloseCheck(Doc ncr) {
        if (!on(QmConfig.Keys.NCR_ITEMS)) return;
        List<Doc> items = store().list(RecordStore.Query.of(QmDocTypes.NCRITEM).data("ncr", ncr.number()).limit(5000));
        List<String> open = new ArrayList<>();
        boolean cause = false, task = false;
        for (Doc i : items) {
            String t = Data.str(i.data(), "itemType");
            if ("CANCELLED".equals(i.status())) continue;
            if ("OPEN".equals(i.status()) && ("TASK".equals(t) || "ACTIVITY".equals(t))) open.add(i.number());
            if ("CAUSE".equals(t)) cause = true;
            if ("TASK".equals(t)) task = true;
        }
        if (!open.isEmpty()) throw new PlatformException.Conflict("Report " + ncr.number() + " has open task or activity item(s) " + String.join(", ", open) + "; complete or cancel them first.");
        if ("EIGHT_D".equals(Data.str(ncr.data(), "notifType")) && !(cause && task)) throw new PlatformException.Invalid("An 8D report needs at least one cause item and one task item before it is closed.");
    }

    public Doc itemBeforeSave(Doc d, boolean creating) {
        requireOn(QmConfig.Keys.NCR_ITEMS, "Notification items");
        if (!creating) return d;
        Doc n = store().find(QmDocTypes.NCR, Data.str(d.data(), "ncr")).orElseThrow(() -> new PlatformException.Invalid("Non-conformance report not found."));
        if ("CLOSED".equals(n.status())) throw new PlatformException.Conflict("Report " + n.number() + " is closed.");
        String t = Data.str(d.data(), "itemType"), code = Data.str(d.data(), "code");
        if (code != null) catalogEntry("ACTIVITY".equals(t) ? "ACTIVITY" : t, code, "Item code");
        if (("TASK".equals(t) || "ACTIVITY".equals(t)) && Data.str(d.data(), "owner") == null) throw new PlatformException.Invalid("A task or activity item names its owner.");
        return d;
    }

    /** Creates one DEFECT item per recorded defect of the report's lot that has no item yet (idempotent). Returns the new item numbers. */
    public List<String> itemsFromDefects(String ncrNumber, String actor, com.alphaxine.alphavyne.platform.numbering.api.NumberingApi numbering) {
        requireOn(QmConfig.Keys.NCR_ITEMS, "Notification items");
        Doc n = store().find(QmDocTypes.NCR, ncrNumber).orElseThrow(() -> new PlatformException.NotFound("Report " + ncrNumber + " not found."));
        String lot = Data.str(n.data(), "lot");
        if (lot == null) throw new PlatformException.Invalid("Report " + n.number() + " names no inspection lot.");
        List<String> have = new ArrayList<>();
        for (Doc i : store().list(RecordStore.Query.of(QmDocTypes.NCRITEM).data("ncr", n.number()).limit(5000))) if (Data.str(i.data(), "source") != null) have.add(Data.str(i.data(), "source"));
        List<String> out = new ArrayList<>();
        Instant at = Instant.now(clock);
        for (Doc x : recordedDefects(lot)) {
            if (have.contains(x.number())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ncr", n.number()); m.put("itemType", "DEFECT"); m.put("code", Data.str(x.data(), "defectCode")); m.put("source", x.number());
            m.put("text", "Defect " + Data.str(x.data(), "defectCode") + " (" + Data.str(x.data(), "defectClass") + ") x " + qtyOf(x) + (Data.str(x.data(), "note") == null ? "" : ": " + Data.str(x.data(), "note")));
            Doc it = store().insert(new Doc(0, QmDocTypes.NCRITEM, numbering.next("QM_" + QmDocTypes.NCRITEM, "*", 0), null, "OPEN", null, null, null, 0, m, actor, at, actor, at, 0));
            out.add(it.number());
        }
        return out;
    }

    // ---- analyses (read only) -------------------------------------------------------------------------------------------------------------

    private static LocalDate dayOf(String iso) { try { return iso == null ? null : LocalDate.parse(iso.length() > 10 ? iso.substring(0, 10) : iso); } catch (RuntimeException e) { return null; } }

    private static boolean within(LocalDate d, LocalDate from, LocalDate to) { return d != null && (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)); }

    /** Pareto of recorded defects by code: count (units), share and cumulative share in basis points, largest first. */
    public Map<String, Object> defectPareto(LocalDate from, LocalDate to, String material, String supplier, String defectClass) {
        Map<String, Long> by = new TreeMap<>();
        long total = 0;
        for (Doc x : store().list(RecordStore.Query.of(QmDocTypes.DEFECT).status("RECORDED").limit(100000))) {
            LocalDate d = dayOf(Data.str(x.data(), "recordedOn"));
            if ((from != null || to != null) && !within(d, from, to)) continue;
            if (material != null && !material.equals(Data.str(x.data(), "material"))) continue;
            if (supplier != null && !supplier.equals(Data.str(x.data(), "supplier"))) continue;
            if (defectClass != null && !defectClass.equals(Data.str(x.data(), "defectClass"))) continue;
            by.merge(Data.str(x.data(), "defectCode"), qtyOf(x), Long::sum); total += qtyOf(x);
        }
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(by.entrySet());
        sorted.sort((a, b) -> { int c = Long.compare(b.getValue(), a.getValue()); return c != 0 ? c : a.getKey().compareTo(b.getKey()); });
        List<Object> rows = new ArrayList<>();
        long cum = 0;
        for (Map.Entry<String, Long> e : sorted) {
            cum += e.getValue();
            String name = activeRefAny(QmDocTypes.CATALOG, e.getKey()).map(c -> Data.str(c.data(), "name")).orElse(null);
            rows.add(Data.mapOf("code", e.getKey(), "name", name, "count", e.getValue(), "shareBp", total == 0 ? 0 : e.getValue() * 10_000 / total, "cumulativeBp", total == 0 ? 0 : cum * 10_000 / total));
        }
        return Data.mapOf("total", total, "rows", rows);
    }

    private Optional<Doc> activeRefAny(String kind, String code) { return store().find("ref." + kind, code); }

    /** Results of one characteristic over the decided lots of a material: rows, statistics and (with both limits) Cp and Cpk in thousandths. Needs at least two measured values. */
    public Map<String, Object> characteristicHistory(String material, String characteristic, LocalDate from, LocalDate to, String supplier) {
        if (material == null || characteristic == null) throw new PlatformException.Invalid("Give the material and the characteristic.");
        List<Object> rows = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        Long lower = null, upper = null;
        long failed = 0, n = 0;
        List<Doc> lots = new ArrayList<>(store().list(RecordStore.Query.of(QmDocTypes.LOT).data("material", material).limit(20000)));
        lots.sort(java.util.Comparator.comparing(l -> String.valueOf(Data.str(l.data(), "decisionAt"))));
        for (Doc l : lots) {
            if (!List.of("ACCEPTED", "ACCEPTED_DEVIATION", "REJECTED").contains(l.status())) continue;
            LocalDate day = dayOf(Data.str(l.data(), "decisionAt"));
            if ((from != null || to != null) && !within(day, from, to)) continue;
            if (supplier != null && !supplier.equals(Data.str(l.data(), "supplier"))) continue;
            for (Map<String, Object> ln : Data.lines(l.data())) {
                if (!characteristic.equals(Data.str(ln, "characteristic"))) continue;
                n++;
                if ("FAIL".equals(Data.str(ln, "verdict"))) failed++;
                Long res = ln.get("resultMilli") == null ? null : Data.lng(ln, "resultMilli");
                if (res != null) values.add(res / 1000.0);
                if (ln.get("lowerMilli") != null) lower = Data.lng(ln, "lowerMilli");
                if (ln.get("upperMilli") != null) upper = Data.lng(ln, "upperMilli");
                rows.add(Data.mapOf("lot", l.number(), "date", day == null ? null : day.toString(), "supplier", Data.str(l.data(), "supplier"), "batch", Data.str(l.data(), "batch"), "resultMilli", res, "verdict", Data.str(ln, "verdict")));
            }
        }
        Map<String, Object> out = Data.mapOf("material", material, "characteristic", characteristic, "results", n, "failed", failed, "rows", rows);
        if (values.size() >= 2) {
            double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0), ss = 0, min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
            for (double v : values) { ss += (v - mean) * (v - mean); min = Math.min(min, v); max = Math.max(max, v); }
            double sd = Math.sqrt(ss / (values.size() - 1));
            out.put("measured", (long) values.size()); out.put("meanMilli", Math.round(mean * 1000)); out.put("stdDevMilli", Math.round(sd * 1000)); out.put("minMilli", Math.round(min * 1000)); out.put("maxMilli", Math.round(max * 1000));
            if (sd > 0 && (lower != null || upper != null)) {
                double lo = lower == null ? Double.NaN : lower / 1000.0, up = upper == null ? Double.NaN : upper / 1000.0;
                if (lower != null && upper != null) out.put("cpMilli", Math.round((up - lo) / (6 * sd) * 1000));
                double cpu = upper == null ? Double.POSITIVE_INFINITY : (up - mean) / (3 * sd), cpl = lower == null ? Double.POSITIVE_INFINITY : (mean - lo) / (3 * sd);
                out.put("cpkMilli", Math.round(Math.min(cpu, cpl) * 1000));
                out.put("note", "Capability is computed from the individual results of decided lots with the limits of the latest lot; it is not a subgroup study (see SPC).");
            }
        } else out.put("note", "Fewer than two measured values: no statistics.");
        return out;
    }
}
