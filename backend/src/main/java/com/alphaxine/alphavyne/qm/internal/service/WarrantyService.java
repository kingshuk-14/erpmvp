package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.DefectNlpProvider;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Post-delivery warranty and defect-liability tracking (QM-010). A claim records the delivery date and the warranty period (claim, else config {@code qm.warranty.default_months});
 * the coverage end and whether the claim is inside the period are computed. An out-of-warranty claim can be accepted only as goodwill. Defect descriptions are grouped by the
 * configured {@link DefectNlpProvider} (config {@code qm.nlp.provider}) into clusters that show the material, count, cost and the root causes already recorded.
 */
@Service
public class WarrantyService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final List<DefectNlpProvider> providers;

    private final List<com.alphaxine.alphavyne.qm.api.DeliveryLookup> deliveries;

    public WarrantyService(RecordStores stores, ConfigApi config, Clock clock, List<DefectNlpProvider> providers, List<com.alphaxine.alphavyne.qm.api.DeliveryLookup> deliveries) { this.stores = stores; this.config = config; this.clock = clock; this.providers = providers; this.deliveries = deliveries; }

    private RecordStore store() { return stores.of("qm"); }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        LocalDate delivered = null, claimed = null;
        try { delivered = LocalDate.parse(Data.str(d.data(), "deliveredOn")); claimed = LocalDate.parse(Data.str(d.data(), "claimedOn")); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
        long months = d.data().get("warrantyMonths") == null ? config.number(QmConfig.Keys.WARRANTY_MONTHS, null) : Data.lng(d.data(), "warrantyMonths");
        if (months < 0) errors.add("The warranty period cannot be negative.");
        if (claimed.isBefore(delivered)) errors.add("The claim is dated before the delivery.");
        if (claimed.isAfter(LocalDate.now(clock))) errors.add("The claim date is in the future.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        String ref = Data.str(d.data(), "deliveryRef");
        if (ref != null && !deliveries.isEmpty() && config.bool(QmConfig.Keys.VERIFY_DELIVERY, null)) {
            com.alphaxine.alphavyne.qm.api.DeliveryLookup.Delivery dl = deliveries.stream().map(l -> l.find(ref)).filter(java.util.Optional::isPresent).map(java.util.Optional::get).findFirst().orElse(null);
            if (dl == null) errors.add("Delivery " + ref + " does not exist in Sales.");
            else {
                if (!"POSTED".equals(dl.status())) errors.add("Delivery " + ref + " is " + dl.status() + ": its goods have not been issued.");
                if (!dl.materials().isEmpty() && !dl.materials().contains(Data.str(d.data(), "material"))) errors.add("Material " + Data.str(d.data(), "material") + " is not on delivery " + ref + " (" + String.join(", ", dl.materials()) + ").");
                if (Data.str(d.data(), "customer") != null && dl.customer() != null && !dl.customer().equals(Data.str(d.data(), "customer"))) errors.add("Delivery " + ref + " went to customer " + dl.customer() + ", not " + Data.str(d.data(), "customer") + ".");
                if (errors.isEmpty() && dl.deliveredOn() != null) {
                    LocalDate issued = LocalDate.parse(dl.deliveredOn());
                    if (!issued.equals(delivered)) { m.put("deliveredOn", issued.toString()); m.put("deliveredOnFrom", "DELIVERY " + ref); delivered = issued; if (claimed.isBefore(delivered)) errors.add("The claim is dated before the goods issue of delivery " + ref + " (" + issued + ")."); }
                    m.put("deliveryVerified", true);
                }
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        LocalDate end = delivered.plusMonths(months);
        m.put("warrantyMonths", months); m.put("coverageEnd", end.toString()); m.put("coverage", claimed.isAfter(end) ? "OUT_OF_WARRANTY" : "IN_WARRANTY");
        m.put("daysAfterDelivery", java.time.temporal.ChronoUnit.DAYS.between(delivered, claimed));
        return d.withData(m);
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> p, String by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("accept".equals(action) && "OUT_OF_WARRANTY".equals(Data.str(d.data(), "coverage")) && !"YES".equals(Data.str(p, "goodwill")))
            throw new PlatformException.Invalid("The claim is outside the warranty period (ended " + Data.str(d.data(), "coverageEnd") + "); accept it only as goodwill, or reject it.");
        for (var e : p.entrySet()) if (e.getValue() != null) m.put(e.getKey(), e.getValue());
        m.put(action + "By", by); m.put(action + "On", LocalDate.now(clock).toString());
        return d.withData(m);
    }

    private DefectNlpProvider provider() {
        String id = config.string(QmConfig.Keys.NLP_PROVIDER, null);
        return providers.stream().filter(p -> p.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No defect-text provider '" + id + "' is installed (config " + QmConfig.Keys.NLP_PROVIDER + ")."));
    }

    /** Groups the (non-rejected) claims in range by the textual similarity of their defect descriptions. */
    public Map<String, Object> clusters(String material, String from, String to) {
        List<Doc> claims = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(QmDocTypes.WARRANTY).limit(100000))) {
            if ("REJECTED".equals(c.status())) continue;
            if (material != null && !material.isBlank() && !material.equals(Data.str(c.data(), "material"))) continue;
            String on = Data.str(c.data(), "claimedOn");
            if (from != null && !from.isBlank() && on.compareTo(from) < 0) continue;
            if (to != null && !to.isBlank() && on.compareTo(to) > 0) continue;
            claims.add(c);
        }
        claims.sort(java.util.Comparator.comparing((Doc c) -> Data.str(c.data(), "claimedOn")).thenComparing(Doc::number));
        List<String> texts = new ArrayList<>();
        for (Doc c : claims) texts.add(String.join(" ", Data.str(c.data(), "description"), String.valueOf(Data.str(c.data(), "failureMode") == null ? "" : Data.str(c.data(), "failureMode")), String.valueOf(Data.str(c.data(), "rootCause") == null ? "" : Data.str(c.data(), "rootCause"))));
        DefectNlpProvider prov = provider();
        long simBp = config.number(QmConfig.Keys.NLP_SIMILARITY, null), minSize = config.number(QmConfig.Keys.NLP_MIN_CLUSTER, null);
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> unclustered = new ArrayList<>();
        int id = 0;
        for (DefectNlpProvider.Cluster c : texts.isEmpty() ? List.<DefectNlpProvider.Cluster>of() : prov.cluster(texts, simBp / 10000.0)) {
            List<Doc> ms = c.members().stream().map(claims::get).toList();
            if (ms.size() < minSize) { ms.forEach(x -> unclustered.add(x.number())); continue; }
            Map<String, Long> mats = new TreeMap<>(), cost = new TreeMap<>();
            TreeSet<String> causes = new TreeSet<>();
            long inWar = 0;
            for (Doc x : ms) {
                mats.merge(String.valueOf(Data.str(x.data(), "material")), 1L, Long::sum);
                if ("IN_WARRANTY".equals(Data.str(x.data(), "coverage"))) inWar++;
                if (Data.str(x.data(), "rootCause") != null) causes.add(Data.str(x.data(), "rootCause"));
                if (x.data().get("repairCost") != null) cost.merge(String.valueOf(Data.str(x.data(), "currency") == null ? "?" : Data.str(x.data(), "currency")), Data.lng(x.data(), "repairCost"), Long::sum);
            }
            out.add(Data.mapOf("cluster", ++id, "size", ms.size(), "terms", c.terms(), "label", String.join(" / ", c.terms()), "claims", ms.stream().map(Doc::number).toList(), "materials", new LinkedHashMap<>(mats),
                    "inWarranty", inWar, "costByCurrency", new LinkedHashMap<>(cost), "rootCauses", new ArrayList<>(causes), "firstClaim", Data.str(ms.get(0).data(), "claimedOn"), "lastClaim", Data.str(ms.get(ms.size() - 1).data(), "claimedOn")));
        }
        return Data.mapOf("provider", prov.id(), "minSimilarityBp", simBp, "minClusterSize", minSize, "claims", claims.size(), "clusters", out, "unclustered", unclustered);
    }

    /**
     * Root-cause suggestion for a claim: the root causes recorded on the other claims of the same cluster (same defect texts under the configured provider; the shipped one is lexical, not a language
     * model), most frequent first. A suggestion for a person to confirm, never written to the claim.
     */
    public Map<String, Object> suggestRootCause(String claim) {
        Doc c = store().find(QmDocTypes.WARRANTY, claim).orElseThrow(() -> new PlatformException.NotFound("Warranty claim " + claim + " does not exist."));
        Map<String, Object> all = clusters(null, null, null);
        Map<String, Long> counts = new TreeMap<>();
        Map<String, List<String>> by = new LinkedHashMap<>();
        String label = null; Object clusterNo = null; long size = 0;
        for (Object o : (List<?>) all.get("clusters")) {
            @SuppressWarnings("unchecked") Map<String, Object> cl = (Map<String, Object>) o;
            List<?> members = (List<?>) cl.get("claims");
            if (!members.contains(claim)) continue;
            label = String.valueOf(cl.get("label")); clusterNo = cl.get("cluster"); size = members.size();
            for (Object n : members) {
                if (claim.equals(n)) continue;
                Doc x = store().find(QmDocTypes.WARRANTY, String.valueOf(n)).orElse(null);
                if (x == null || Data.str(x.data(), "rootCause") == null) continue;
                counts.merge(Data.str(x.data(), "rootCause"), 1L, Long::sum); by.computeIfAbsent(Data.str(x.data(), "rootCause"), k -> new ArrayList<>()).add(x.number());
            }
        }
        List<Map<String, Object>> sug = new ArrayList<>();
        counts.entrySet().stream().sorted((a, b) -> b.getValue() != a.getValue().longValue() ? Long.compare(b.getValue(), a.getValue()) : a.getKey().compareTo(b.getKey())).forEach(e -> sug.add(Data.mapOf("rootCause", e.getKey(), "claims", by.get(e.getKey()), "count", e.getValue())));
        String note = clusterNo == null ? "No cluster contains this claim yet (fewer similar claims than the minimum cluster size)." : sug.isEmpty() ? "Similar claims exist but none has a root cause recorded yet." : "Based on the root causes of similar claims; confirm before using.";
        return Data.mapOf("claim", claim, "cluster", clusterNo, "label", label, "clusterSize", size, "suggestions", sug, "note", note, "provider", all.get("provider"));
    }
}
