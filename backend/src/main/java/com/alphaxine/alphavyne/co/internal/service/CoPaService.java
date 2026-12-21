package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.CsvOut;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Configurable profitability analysis (CO-051). The operating concern, its characteristics, value fields and derivation rules are reference data; the lines are created by the transfer of facts, by settlement
 * to a segment and by nothing else. Every write is behind co.pa.enabled. Reads never change anything. Amounts are integer minor units of the concern currency; a fact in another currency is not converted but counted
 * as skipped.
 */
@Service
public class CoPaService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final List<ProfitabilitySource> sources;
    private final NumberingApi numbering;
    private final Clock clock;

    public CoPaService(RecordStores stores, ConfigApi config, List<ProfitabilitySource> sources, NumberingApi numbering, Clock clock) { this.stores = stores; this.config = config; this.sources = sources; this.numbering = numbering; this.clock = clock; }

    /** The profit centre of a cost centre comes from the cost-centre assignment master; blank when none is set. */
    private String profitCentreOf(String costCentre) {
        if (costCentre == null) return null;
        return store().find("ref." + CoDocTypes.CC_ASSIGNMENT, costCentre).filter(x -> "ACTIVE".equals(x.status())).map(x -> Data.str(x.data(), "profitCentre")).orElse(null);
    }

    private RecordStore store() { return stores.of("co"); }

    /** A concern with everything that belongs to it. */
    public record Def(Doc concern, Map<String, Doc> chars, Map<String, Doc> values, List<Doc> rules) {
        public String currency() { return Data.str(concern.data(), "currency"); }
        public String basis() { return Data.str(concern.data(), "basis"); }
    }

    public boolean enabled(String company) { return config.bool(CoPa.CFG_ENABLED, company); }

    public void requireEnabled(String company) {
        if (!enabled(company)) throw new PlatformException.Conflict("Profitability analysis is switched off (configuration " + CoPa.CFG_ENABLED + ").");
    }

    public Def def(String concernCode) {
        Doc c = store().find("ref." + CoPa.CONCERN, concernCode == null ? "" : concernCode.trim().toUpperCase()).orElseThrow(() -> new PlatformException.Invalid("Operating concern " + concernCode + " does not exist."));
        if (!"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Operating concern " + c.number() + " is switched off.");
        Map<String, Doc> chars = new TreeMap<>(), vals = new TreeMap<>();
        for (Doc d : store().list(RecordStore.Query.of("ref." + CoPa.CHARACTERISTIC).status("ACTIVE").data("concern", c.number()).limit(2000))) chars.put(d.number(), d);
        for (Doc d : store().list(RecordStore.Query.of("ref." + CoPa.VALUE_FIELD).status("ACTIVE").data("concern", c.number()).limit(2000))) vals.put(d.number(), d);
        List<Doc> rules = new ArrayList<>(store().list(RecordStore.Query.of("ref." + CoPa.DERIVATION).status("ACTIVE").data("concern", c.number()).limit(5000)));
        rules.sort(Comparator.comparingLong((Doc r) -> Data.lng(r.data(), "priority")).thenComparing(Doc::number));
        return new Def(c, chars, vals, rules);
    }

    private static boolean matches(String pattern, String value) {
        if (value == null) return false;
        return pattern.endsWith("*") ? value.startsWith(pattern.substring(0, pattern.length() - 1)) : pattern.equals(value);
    }

    /** Fills empty characteristics: a SEGMENT characteristic from the profit centre master, then the derivation rules by priority (first match wins; repeated until nothing changes). */
    public Map<String, String> derive(Def d, Map<String, String> given) {
        Map<String, String> out = new LinkedHashMap<>();
        if (given != null) given.forEach((k, v) -> { if (v != null && !v.isBlank()) out.put(k, v.trim()); });
        for (Doc ch : d.chars().values()) {
            if (!"SEGMENT".equals(Data.str(ch.data(), "source")) || out.containsKey(ch.number())) continue;
            String pc = null;
            for (Doc o : d.chars().values()) if ("PROFIT_CENTRE".equals(Data.str(o.data(), "source")) && out.get(o.number()) != null) pc = out.get(o.number());
            if (pc != null) store().find("ref." + CoA1.PC_ATTR, pc).filter(x -> "ACTIVE".equals(x.status())).map(x -> Data.str(x.data(), "segment")).ifPresent(sg -> out.put(ch.number(), sg));
        }
        for (int pass = 0; pass <= d.rules().size(); pass++) {
            boolean changed = false;
            for (Doc r : d.rules()) {
                String target = Data.str(r.data(), "target");
                if (out.containsKey(target) || !d.chars().containsKey(target)) continue;
                if (matches(Data.str(r.data(), "sourceValue"), out.get(Data.str(r.data(), "sourceChar")))) { out.put(target, Data.str(r.data(), "targetValue")); changed = true; }
            }
            if (!changed) break;
        }
        return out;
    }

    /** Problems of a characteristic set (empty = acceptable). */
    public List<String> checkChars(Def d, Map<String, String> chars) {
        List<String> e = new ArrayList<>();
        for (var en : chars.entrySet()) {
            Doc ch = d.chars().get(en.getKey());
            if (ch == null) { e.add("Characteristic " + en.getKey() + " is not defined in operating concern " + d.concern().number() + "."); continue; }
            long max = ch.data().get("maxLength") == null ? 40 : Data.lng(ch.data(), "maxLength");
            if (en.getValue().length() > max) e.add("The value of " + en.getKey() + " is longer than " + max + " characters.");
            String allowed = Data.str(ch.data(), "allowedValues");
            if (allowed != null && java.util.Arrays.stream(allowed.split(",")).map(String::trim).noneMatch(en.getValue()::equals)) e.add("'" + en.getValue() + "' is not an allowed value of " + en.getKey() + " (" + allowed + ").");
        }
        for (Doc ch : d.chars().values()) if ("YES".equals(Data.str(ch.data(), "required")) && !chars.containsKey(ch.number())) e.add("Characteristic " + ch.number() + " is required and has no value (after derivation).");
        return e;
    }

    private static String text(Map<String, String> chars) { StringBuilder sb = new StringBuilder(); chars.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : ";").append(k).append('=').append(v)); return sb.toString(); }

    private long margin(Def d, Map<String, Long> values) {
        long m = 0;
        for (var e : values.entrySet()) { String s = Data.str(d.values().get(e.getKey()).data(), "sign"); m += "PLUS".equals(s) ? e.getValue() : "MINUS".equals(s) ? -e.getValue() : 0; }
        return m;
    }

    /** Posts one profitability line. Idempotent per non-blank {@code sourceKey} (a key already posted and not reversed is skipped: returns null). */
    public Doc post(String concern, String company, LocalDate date, Map<String, String> characteristics, Map<String, Long> values, String source, String sourceKey, String text, String actor) {
        requireEnabled(company);
        Def d = def(concern);
        List<String> errors = new ArrayList<>();
        Map<String, String> chars = derive(d, characteristics);
        errors.addAll(checkChars(d, chars));
        if (values == null || values.values().stream().allMatch(v -> v == 0)) errors.add("A profitability line needs an amount in at least one value field.");
        else for (String k : values.keySet()) if (!d.values().containsKey(k)) errors.add("Value field " + k + " is not defined in operating concern " + d.concern().number() + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (sourceKey != null && !store().list(RecordStore.Query.of(CoPa.LINE).status("POSTED").data("sourceKey", sourceKey).limit(1)).isEmpty()) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("concern", d.concern().number()); m.put("companyCode", company); m.put("postingDate", date.toString()); m.put("currency", d.currency()); m.put("source", source); if (sourceKey != null) m.put("sourceKey", sourceKey);
        m.put("chars", new LinkedHashMap<>(chars)); m.put("characteristics", text(chars)); m.put("values", new LinkedHashMap<>(values)); if (text != null) m.put("text", text);
        Instant at = Instant.now(clock);
        return store().insert(new Doc(0, CoPa.LINE, numbering.next("CO_" + CoPa.LINE, "*", 0), company, "POSTED", null, date, d.currency(), margin(d, values), m, actor, at, actor, at, 0));
    }

    /** Marks every posted line of the source reversed (they leave all reports); returns how many. */
    public int reverseBySource(String source, String actor) {
        int n = 0;
        for (Doc l : store().list(RecordStore.Query.of(CoPa.LINE).status("POSTED").data("source", source).limit(100_000))) {
            store().update(new Doc(l.id(), l.kind(), l.number(), l.companyCode(), "REVERSED", l.partnerId(), l.docDate(), l.currency(), l.amount(), l.data(), l.createdBy(), l.createdAt(), actor, Instant.now(clock), l.version()));
            n++;
        }
        return n;
    }

    // ---- transfer -----------------------------------------------------------------------------------------------------------------------

    private static String factOf(ProfitabilitySource.Kind k) {
        return switch (k) { case REVENUE -> "REVENUE"; case COGS -> "COGS"; case PROJECT_COST, BOOKED_LABOUR -> "PROJECT_COST"; case LABOUR_COST -> "LABOUR_COST"; case UNRATED_HOURS -> null; };
    }

    private Map<String, String> bySource(Def d, Map<String, String> byName) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Doc ch : d.chars().values()) { String v = byName.get(Data.str(ch.data(), "source")); if (v != null && !v.isBlank() && !"(none)".equals(v)) out.put(ch.number(), v.trim()); }
        return out;
    }

    /**
     * Transfers facts of the period into the concern, one line per fact, each once: COSTING takes the revenue and cost facts of the sales and project modules (value field by fact), ACCOUNT takes the posted
     * cost-centre actuals (value field by the cost element range). Facts in another currency, facts no value field wants and lines that fail validation are counted and listed, never converted or forced.
     */
    public Map<String, Object> transfer(String concern, String company, LocalDate from, LocalDate to, String actor) {
        requireEnabled(company);
        Def d = def(concern);
        int created = 0, already = 0, otherCurrency = 0, noField = 0;
        List<String> problems = new ArrayList<>();
        Map<String, String> factField = new LinkedHashMap<>();
        for (Doc v : d.values().values()) if (!"NONE".equals(Data.str(v.data(), "fact"))) factField.putIfAbsent(Data.str(v.data(), "fact"), v.number());
        if ("COSTING".equals(d.basis())) {
            for (ProfitabilitySource s : sources) for (ProfitabilitySource.Fact f : s.facts(company, from, to)) {
                String fact = factOf(f.kind());
                if (fact == null || !factField.containsKey(fact)) { noField++; continue; }
                if (!d.currency().equals(f.currency())) { otherCurrency++; continue; }
                Map<String, String> byName = new LinkedHashMap<>();
                byName.put("PRODUCT", f.product()); byName.put("CUSTOMER", f.customer()); byName.put("CHANNEL", f.channel()); byName.put("PROJECT", f.project());
                try {
                    Doc l = post(d.concern().number(), company, f.date(), bySource(d, byName), Map.of(factField.get(fact), f.amount()), "XFER:" + d.concern().number(), "XFER:" + d.concern().number() + ":" + f.source() + ":" + f.kind() + ":" + f.ref(), f.source() + " " + f.ref(), actor);
                    if (l == null) already++; else created++;
                } catch (PlatformException.Invalid ex) { problems.add(f.source() + " " + f.ref() + ": " + ex.getMessage()); }
            }
        } else {
            for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(500_000))) {
                LocalDate dt = a.docDate();
                if (dt == null || (from != null && dt.isBefore(from)) || (to != null && dt.isAfter(to))) continue;
                String el = Data.str(a.data(), "costElement"), field = null;
                for (Doc v : d.values().values()) {
                    if (!"ACTUAL".equals(Data.str(v.data(), "fact"))) continue;
                    String lo = Data.str(v.data(), "elementFrom"), hi = Data.str(v.data(), "elementTo");
                    if ((lo == null || el.compareTo(lo) >= 0) && (hi == null || el.compareTo(hi) <= 0)) { field = v.number(); break; }
                }
                if (field == null) { noField++; continue; }
                if (!d.currency().equals(a.currency())) { otherCurrency++; continue; }
                Map<String, String> byName = new LinkedHashMap<>();
                byName.put("COST_CENTRE", Data.str(a.data(), "costCentre")); byName.put("PROFIT_CENTRE", profitCentreOf(Data.str(a.data(), "costCentre"))); byName.put("ORDER", Data.str(a.data(), "internalOrder"));
                try {
                    Doc l = post(d.concern().number(), company, dt, bySource(d, byName), Map.of(field, a.amount()), "XFER:" + d.concern().number(), "XFER:" + d.concern().number() + ":ACTUAL:" + a.number(), "Actual " + a.number(), actor);
                    if (l == null) already++; else created++;
                } catch (PlatformException.Invalid ex) { problems.add("Actual " + a.number() + ": " + ex.getMessage()); }
            }
        }
        return Data.mapOf("concern", d.concern().number(), "basis", d.basis(), "company", company, "created", (long) created, "alreadyTransferred", (long) already, "skippedOtherCurrency", (long) otherCurrency, "skippedNoValueField", (long) noField,
                "problems", problems, "note", "Each fact is transferred once; a fact in another currency than the concern is not converted.");
    }

    /** Reverses every line of one transfer batch source of a concern (all of them: the transfer is idempotent, so it can be run again). */
    public int reverseTransfer(String concern, String actor) { return reverseBySource("XFER:" + concern.trim().toUpperCase(), actor); }

    // ---- report -------------------------------------------------------------------------------------------------------------------------

    private static Map<String, String> parseFilter(String filter) {
        Map<String, String> out = new LinkedHashMap<>();
        if (filter != null) for (String p : filter.split(";")) { int i = p.indexOf('='); if (i > 0 && !p.substring(i + 1).isBlank()) out.put(p.substring(0, i).trim(), p.substring(i + 1).trim()); }
        return out;
    }

    /** Value fields by the rows of one to three characteristics, optionally one characteristic across the columns (margin only), filtered by characteristic values (KEY=VALUE;KEY=VALUE) and dates. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String concern, String company, String rows, String cols, String filter, LocalDate from, LocalDate to) {
        Def d = def(concern);
        List<String> rowKeys = new ArrayList<>();
        if (rows != null) for (String r : rows.split(",")) if (!r.isBlank()) rowKeys.add(r.trim().toUpperCase());
        if (rowKeys.size() > 3) throw new PlatformException.Invalid("Analyse by at most three characteristics.");
        for (String k : rowKeys) if (!d.chars().containsKey(k)) throw new PlatformException.Invalid("Characteristic " + k + " is not defined in operating concern " + d.concern().number() + ".");
        String colKey = cols == null || cols.isBlank() ? null : cols.trim().toUpperCase();
        if (colKey != null && !d.chars().containsKey(colKey)) throw new PlatformException.Invalid("Characteristic " + colKey + " is not defined in operating concern " + d.concern().number() + ".");
        Map<String, String> flt = parseFilter(filter);
        Map<String, long[]> byRow = new TreeMap<>();   // row key -> value fields in order + margin
        Map<String, Long> cells = new TreeMap<>();
        List<String> valueFields = new ArrayList<>(d.values().keySet());
        long[] total = new long[valueFields.size() + 1];
        long lines = 0;
        for (Doc l : store().list(RecordStore.Query.of(CoPa.LINE).status("POSTED").data("concern", d.concern().number()).limit(1_000_000))) {
            if (company != null && !company.isBlank() && !company.equals(l.companyCode())) continue;
            LocalDate dt = l.docDate();
            if (dt != null && ((from != null && dt.isBefore(from)) || (to != null && dt.isAfter(to)))) continue;
            Map<String, Object> chars = l.data().get("chars") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            boolean ok = true;
            for (var f : flt.entrySet()) if (!f.getValue().equals(String.valueOf(chars.get(f.getKey())))) { ok = false; break; }
            if (!ok) continue;
            StringBuilder key = new StringBuilder();
            for (String k : rowKeys) key.append(chars.get(k) == null ? "(none)" : chars.get(k)).append('\u0000');
            long[] acc = byRow.computeIfAbsent(key.toString(), x -> new long[valueFields.size() + 1]);
            Map<String, Object> vals = l.data().get("values") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            long mg = 0;
            for (int i = 0; i < valueFields.size(); i++) {
                Object v = vals.get(valueFields.get(i));
                long amt = v == null ? 0 : Data.dec(v).longValue();
                acc[i] += amt; total[i] += amt;
                String s = Data.str(d.values().get(valueFields.get(i)).data(), "sign");
                mg += "PLUS".equals(s) ? amt : "MINUS".equals(s) ? -amt : 0;
            }
            acc[valueFields.size()] += mg; total[valueFields.size()] += mg; lines++;
            if (colKey != null) cells.merge(key + "\u0001" + (chars.get(colKey) == null ? "(none)" : chars.get(colKey)), mg, Long::sum);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : byRow.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            String[] parts = e.getKey().split("\u0000", -1);
            for (int i = 0; i < rowKeys.size(); i++) row.put(rowKeys.get(i), parts[i]);
            Map<String, Object> v = new LinkedHashMap<>();
            for (int i = 0; i < valueFields.size(); i++) v.put(valueFields.get(i), e.getValue()[i]);
            row.put("values", v); row.put("margin", e.getValue()[valueFields.size()]);
            out.add(row);
        }
        Map<String, Object> tv = new LinkedHashMap<>();
        for (int i = 0; i < valueFields.size(); i++) tv.put(valueFields.get(i), total[i]);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("concern", d.concern().number()); res.put("currency", d.currency()); res.put("basis", d.basis()); res.put("rowCharacteristics", rowKeys); res.put("valueFields", valueFields); res.put("rows", out); res.put("totals", tv); res.put("totalMargin", total[valueFields.size()]); res.put("lines", lines);
        if (colKey != null) {
            List<Map<String, Object>> cellOut = new ArrayList<>();
            for (var e : cells.entrySet()) { String[] p = e.getKey().split("\u0001", 2); cellOut.add(Data.mapOf("row", p[0].replace('\u0000', ' ').trim(), "col", p[1], "margin", e.getValue())); }
            res.put("columnCharacteristic", colKey); res.put("cells", cellOut);
        }
        res.put("note", "Margin = value fields marked PLUS less those marked MINUS. A line without a value for a characteristic is shown as (none). Amounts are in the currency of the concern.");
        return res;
    }

    @SuppressWarnings("unchecked")
    public String reportCsv(Map<String, Object> r) {
        List<String> rowKeys = (List<String>) r.get("rowCharacteristics"), fields = (List<String>) r.get("valueFields");
        List<String> header = new ArrayList<>(rowKeys); header.addAll(fields); header.add("MARGIN");
        List<List<Object>> out = new ArrayList<>();
        for (Map<String, Object> row : (List<Map<String, Object>>) r.get("rows")) {
            List<Object> line = new ArrayList<>();
            for (String k : rowKeys) line.add(row.get(k));
            Map<String, Object> v = (Map<String, Object>) row.get("values");
            for (String f : fields) line.add(v.get(f));
            line.add(row.get("margin")); out.add(line);
        }
        return CsvOut.write(header, out);
    }
}
