package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Sample size and inspection level rules of incoming inspection (QM-001, QM-002), all driven by configuration documents of the customer:
 * <ul>
 * <li>sample-size tables (document SAMPLETABLE: lot-size bands with sample size, acceptance and rejection numbers). The product ships none; a plan of sample type TABLE names an active table.
 * A lot whose table is missing, inactive or has no band for the lot size is inspected in full (the safe side) and says so.</li>
 * <li>dynamic modification rule sets (document DYNMOD, setting qm.dynmod.enabled, default off): the supplier quality score of the last qm.dynmod.window_days decides NORMAL, TIGHTENED,
 * REDUCED or SKIP, by score bands of the customer's choosing. Too little history, no matching rule or no band means NORMAL.</li>
 * </ul>
 * No quality standard and no sampling plan is coded here.
 */
final class InspectionRules {
    record Sample(long sampleMilli, Long acceptNumber, Long rejectNumber, String table, String note) {}

    record Level(String rule, String level, long factorBp, long skipEvery, long scoreBp, String note) {
        static Level normal(String note) { return new Level(null, "NORMAL", 10_000, 0, -1, note); }
    }

    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final SupplierQualityService scores;

    InspectionRules(RecordStores stores, ConfigApi config, Clock clock, SupplierQualityService scores) { this.stores = stores; this.config = config; this.clock = clock; this.scores = scores; }

    private RecordStore store() { return stores.of("qm"); }

    // ---- sample size ----

    Sample sample(Doc plan, long lotMilli) {
        String t = Data.str(plan.data(), "sampleType");
        if ("ALL".equals(t)) return new Sample(lotMilli, null, null, null, null);
        if ("TABLE".equals(t)) return fromTable(plan, lotMilli);
        long v = Data.lng(plan.data(), "sampleValue");
        long s = "FIXED".equals(t) ? v * 1000 : BigDecimal.valueOf(lotMilli).multiply(BigDecimal.valueOf(v)).divide(BigDecimal.valueOf(100), 0, RoundingMode.UP).longValueExact();
        return new Sample(Math.min(s, lotMilli), null, null, null, null);
    }

    private Sample fromTable(Doc plan, long lotMilli) {
        String no = Data.str(plan.data(), "sampleTable");
        Doc table = no == null ? null : store().find(QmDocTypes.SAMPLETABLE, no).orElse(null);
        if (table == null || !"ACTIVE".equals(table.status())) return new Sample(lotMilli, null, null, no, "Sample-size table " + no + " is " + (table == null ? "missing" : table.status()) + "; the whole lot is inspected.");
        long units = (lotMilli + 999) / 1000;
        for (Map<String, Object> b : Data.lines(table.data())) {
            if (units >= Data.lng(b, "lotFrom") && units <= Data.lng(b, "lotTo"))
                return new Sample(Math.min(Data.lng(b, "sampleSize") * 1000, lotMilli), Data.lng(b, "acceptNumber"), Data.lng(b, "rejectNumber"), table.number(), null);
        }
        return new Sample(lotMilli, null, null, table.number(), "Sample-size table " + table.number() + " has no band for a lot of " + units + " units; the whole lot is inspected.");
    }

    /** Validation of a table document: bands are whole, ordered, do not overlap; the acceptance number is below the rejection number; a sample is not larger than the largest lot of its band. */
    static void validateTable(Doc d) {
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> bands = new ArrayList<>(Data.lines(d.data()));
        if (bands.isEmpty()) errors.add("A sample-size table needs at least one lot-size band.");
        bands.sort(Comparator.comparingLong(b -> Data.lng(b, "lotFrom")));
        long prevTo = -1;
        int i = 0;
        for (Map<String, Object> b : bands) {
            i++;
            long from = Data.lng(b, "lotFrom"), to = Data.lng(b, "lotTo"), n = Data.lng(b, "sampleSize"), ac = Data.lng(b, "acceptNumber"), re = Data.lng(b, "rejectNumber");
            if (from < 1 || to < from) errors.add("Band " + i + ": the lot size range " + from + " to " + to + " is not valid (from 1, to at least from).");
            if (from <= prevTo) errors.add("Band " + i + ": lot sizes from " + from + " overlap the previous band (ends at " + prevTo + ").");
            if (n < 1) errors.add("Band " + i + ": the sample size must be at least 1.");
            if (n > to) errors.add("Band " + i + ": the sample size " + n + " is larger than the largest lot of the band (" + to + ").");
            if (ac < 0 || re <= ac) errors.add("Band " + i + ": the rejection number must be above the acceptance number (which is not negative).");
            if (re > n) errors.add("Band " + i + ": the rejection number " + re + " is larger than the sample size " + n + ".");
            prevTo = Math.max(prevTo, to);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    /** Validation of a rule set document. */
    static void validateDynMod(Doc d) {
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> bands = new ArrayList<>(Data.lines(d.data()));
        if (bands.isEmpty()) errors.add("A rule set needs at least one score band.");
        if (d.data().get("minLots") == null || Data.lng(d.data(), "minLots") < 1) errors.add("Minimum decided lots must be at least 1.");
        bands.sort(Comparator.comparingLong(b -> Data.lng(b, "scoreFromBp")));
        long prevTo = -1;
        int i = 0;
        for (Map<String, Object> b : bands) {
            i++;
            long from = Data.lng(b, "scoreFromBp"), to = Data.lng(b, "scoreToBp");
            String lv = Data.str(b, "level");
            if (from < 0 || to > 10_000 || to < from) errors.add("Band " + i + ": the score range " + from + " to " + to + " must lie within 0 and 10000 basis points.");
            if (from <= prevTo) errors.add("Band " + i + ": scores from " + from + " overlap the previous band (ends at " + prevTo + ").");
            if (("TIGHTENED".equals(lv) || "REDUCED".equals(lv))) {
                long f = b.get("sampleFactorBp") == null ? 0 : Data.lng(b, "sampleFactorBp");
                if (f <= 0) errors.add("Band " + i + ": level " + lv + " needs a sample size factor.");
                else if ("TIGHTENED".equals(lv) && f <= 10_000) errors.add("Band " + i + ": a tightened sample is larger (factor above 10000).");
                else if ("REDUCED".equals(lv) && f >= 10_000) errors.add("Band " + i + ": a reduced sample is smaller (factor below 10000).");
            }
            if ("SKIP".equals(lv) && (b.get("skipEvery") == null || Data.lng(b, "skipEvery") < 2)) errors.add("Band " + i + ": level SKIP needs 'inspect every Nth receipt' of at least 2 (a rule that never inspects is refused).");
            prevTo = Math.max(prevTo, to);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    // ---- dynamic modification ----

    boolean dynamicEnabled() { return config.bool(QmConfig.Keys.DYNMOD_ENABLED, null); }

    /** The most specific active rule set: supplier and material, then supplier, then material, then a general one. */
    private Optional<Doc> ruleSet(String supplier, String material) {
        Doc best = null;
        int bestRank = -1;
        for (Doc r : store().list(RecordStore.Query.of(QmDocTypes.DYNMOD).status("ACTIVE").limit(1000))) {
            String s = Data.str(r.data(), "supplier"), m = Data.str(r.data(), "material");
            if ((s != null && !s.equals(supplier)) || (m != null && !m.equals(material))) continue;
            int rank = (s != null ? 2 : 0) + (m != null ? 1 : 0);
            if (rank > bestRank || (rank == bestRank && r.number().compareTo(best.number()) < 0)) { best = r; bestRank = rank; }
        }
        return Optional.ofNullable(best);
    }

    Level level(String supplier, String material) {
        if (!dynamicEnabled()) return Level.normal(null);
        if (supplier == null) return Level.normal("No supplier on the receipt.");
        Optional<Doc> rs = ruleSet(supplier, material);
        if (rs.isEmpty()) return Level.normal("No active rule set applies.");
        long window = Math.max(1, config.number(QmConfig.Keys.DYNMOD_WINDOW, null));
        LocalDate today = LocalDate.now(clock);
        Optional<SupplierQualityService.Row> row = scores.scorecards(today.minusDays(window), today).stream().filter(r -> r.supplier().equals(supplier)).findFirst();
        long minLots = Data.lng(rs.get().data(), "minLots");
        if (row.isEmpty() || row.get().lots() < minLots) return Level.normal("Supplier " + supplier + " has " + row.map(SupplierQualityService.Row::lots).orElse(0L) + " decided lot(s) in the last " + window + " days; rule set " + rs.get().number() + " needs " + minLots + ".");
        long score = row.get().qualityBp();
        for (Map<String, Object> b : Data.lines(rs.get().data())) {
            if (score >= Data.lng(b, "scoreFromBp") && score <= Data.lng(b, "scoreToBp"))
                return new Level(rs.get().number(), Data.str(b, "level"), b.get("sampleFactorBp") == null ? 10_000 : Data.lng(b, "sampleFactorBp"), b.get("skipEvery") == null ? 0 : Data.lng(b, "skipEvery"), score, null);
        }
        return new Level(rs.get().number(), "NORMAL", 10_000, 0, score, "Score " + score + " is in no band of " + rs.get().number() + ".");
    }

    /** Receipts skipped since the supplier's material was last inspected at goods receipt. */
    long skippedSinceLastLot(String supplier, String material) {
        long lastLot = 0;
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).data("supplier", supplier).limit(100000)))
            if ("GOODS_RECEIPT".equals(Data.str(l.data(), "origin")) && material.equals(Data.str(l.data(), "material"))) lastLot = Math.max(lastLot, l.id());
        long n = 0;
        for (Doc k : store().list(RecordStore.Query.of(QmDocTypes.SKIPLOT).data("supplier", supplier).limit(100000)))
            if (material.equals(Data.str(k.data(), "material")) && k.id() > lastLot) n++;
        return n;
    }

    /** True when this receipt is skipped (the rule says SKIP and fewer than N-1 receipts were skipped since the last inspection). */
    boolean skips(Level lv, String supplier, String material) { return "SKIP".equals(lv.level()) && skippedSinceLastLot(supplier, material) + 1 < lv.skipEvery(); }
}
