package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.DigitalTwinProvider;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Digital-twin linkage of equipment (PM-010). The twin identifier on the equipment is validated (format and uniqueness across the fleet) and resolved through a
 * {@link DigitalTwinProvider} chosen in configuration. The scoping report lists, per equipment, whether a twin is linked, how many sensor profiles and readings exist,
 * how fresh the last reading is and whether the equipment is a predictive candidate by breakdown count, so a predictive-maintenance rollout can be scoped from facts.
 */
@Service
public class DigitalTwinService {
    static final Pattern TWIN_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9:._/;-]{1,127}");
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final List<DigitalTwinProvider> providers;

    public DigitalTwinService(RecordStores stores, ConfigApi config, Clock clock, List<DigitalTwinProvider> providers) { this.stores = stores; this.config = config; this.clock = clock; this.providers = providers; }

    private RecordStore store() { return stores.of("pm"); }

    /** Format and uniqueness of the identifier; called when equipment is saved. */
    public void validateTwinId(String equipment, String twinId) {
        if (twinId == null || twinId.isBlank()) return;
        if (!TWIN_ID.matcher(twinId.trim()).matches()) throw new PlatformException.Invalid("The digital-twin identifier may contain letters, digits and : . _ / ; - (2 to 128 characters).");
        for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(100000)))
            if (!o.number().equals(equipment) && twinId.trim().equals(Data.str(o.data(), "twinId"))) throw new PlatformException.Invalid("Digital twin " + twinId.trim() + " is already linked to equipment " + o.number() + ".");
    }

    private DigitalTwinProvider provider() {
        String id = String.valueOf(config.string(PmModuleConfig.Keys.TWIN_PROVIDER, null));
        return providers.stream().filter(p -> p.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No digital-twin provider " + id + " is installed (config " + PmModuleConfig.Keys.TWIN_PROVIDER + ")."));
    }

    public DigitalTwinProvider.TwinState state(String equipment) {
        Doc eq = store().find(PmDocTypes.EQUIPMENT, equipment).orElseThrow(() -> new PlatformException.NotFound("Equipment " + equipment + " does not exist."));
        String twin = Data.str(eq.data(), "twinId");
        if (twin == null) throw new PlatformException.Invalid("Equipment " + equipment + " has no digital-twin identifier.");
        try { return provider().state(twin, equipment); }
        catch (PlatformException e) { throw e; }
        catch (RuntimeException e) { return new DigitalTwinProvider.TwinState(twin, config.string(PmModuleConfig.Keys.TWIN_PROVIDER, null), "UNREACHABLE", null, Map.of(), "The provider failed: " + e.getClass().getSimpleName()); }
    }

    /** Scoping report for predictive maintenance: one row per active equipment. */
    public Map<String, Object> scope() {
        long staleHours = Math.max(1, config.number(PmModuleConfig.Keys.TWIN_STALE_HOURS, null)), candidate = Math.max(1, config.number(PmModuleConfig.Keys.CANDIDATE_FAILURES, null));
        Map<String, Long> profiles = new LinkedHashMap<>(), readings = new LinkedHashMap<>(), failures = new LinkedHashMap<>();
        Map<String, Instant> last = new LinkedHashMap<>();
        for (Doc p : store().list(RecordStore.Query.of(PmDocTypes.SENSORPROFILE).status("ACTIVE").limit(100000))) profiles.merge(Data.str(p.data(), "equipment"), 1L, Long::sum);
        for (Doc r : store().list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000))) {
            String e = Data.str(r.data(), "equipment"); readings.merge(e, 1L, Long::sum);
            Instant at = Instant.parse(Data.str(r.data(), "readingAt")); if (last.get(e) == null || at.isAfter(last.get(e))) last.put(e, at);
        }
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000))) if ("BREAKDOWN".equals(Data.str(n.data(), "type")) && !"CANCELLED".equals(n.status())) failures.merge(Data.str(n.data(), "equipment"), 1L, Long::sum);
        List<Map<String, Object>> rows = new ArrayList<>();
        Instant now = Instant.now(clock);
        int linked = 0, ready = 0;
        for (Doc eq : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).status("ACTIVE").limit(100000))) {
            String n = eq.number(), twin = Data.str(eq.data(), "twinId");
            long pf = profiles.getOrDefault(n, 0L), rd = readings.getOrDefault(n, 0L), fl = failures.getOrDefault(n, 0L);
            Instant l = last.get(n);
            String fresh = l == null ? "NO_DATA" : Duration.between(l, now).toHours() > staleHours ? "STALE" : "FRESH";
            boolean isCandidate = fl >= candidate;
            // ready for predictive scoring: a twin, a sensor profile and fresh data; the next step otherwise
            String next = twin == null ? "Link a digital-twin identifier" : pf == 0 ? "Define a sensor profile" : rd == 0 ? "Connect the sensor feed" : "STALE".equals(fresh) ? "Restore the sensor feed" : "Ready for predictive monitoring";
            if (twin != null) linked++;
            if ("Ready for predictive monitoring".equals(next)) ready++;
            rows.add(Data.mapOf("equipment", n, "name", Data.str(eq.data(), "name"), "twinId", twin, "sensorProfiles", pf, "readings", rd, "lastReadingAt", l == null ? null : l.toString(), "freshness", fresh, "failures", fl, "predictiveCandidate", isCandidate, "nextStep", next));
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> Boolean.TRUE.equals(r.get("predictiveCandidate")) ? 0 : 1).thenComparing(r -> String.valueOf(r.get("equipment"))));
        return Data.mapOf("provider", config.string(PmModuleConfig.Keys.TWIN_PROVIDER, null), "equipment", rows.size(), "twinLinked", linked, "readyForPredictive", ready, "rows", rows);
    }
}
