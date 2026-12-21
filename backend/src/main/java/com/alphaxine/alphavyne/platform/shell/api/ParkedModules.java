package com.alphaxine.alphavyne.platform.shell.api;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * WP-16: the modules that are parked (outside the pilot: schema retained, no support). Driven by one configuration list, {@code alphavyne.module.parked}
 * (environment {@code MODULE_PARKED}, comma separated module ids); the UI shows a banner on every page of a parked module. Removing an id from the list
 * removes its banner. This changes presentation only: it never disables, hides or enables an endpoint.
 */
@Component
public class ParkedModules {
    // one module per line, so that un-parking a module (a line removed) merges cleanly with another module's change
    public static final String DEFAULTS = "ewm"
            + ",tm"
            + ",pm"
            + ",plm"
            + ",wm";   // pp and qm were un-parked on 2026-12-08 (wave 9b)
    public static final String MESSAGE = "Not part of your pilot \u2014 schema retained, no support";

    /** Navigation entries of features that will not exist in the pilot (dead links fail late): launcher tile ids and module routes. The supplier portal tile (/src-portal) IS hidden by default (A-741, 2026-12-08): the pilot has no external suppliers; it comes back behind its own decision. A launcher tile id is matched with or without the leading slash. */
    public static final String HIDDEN_DEFAULTS = "/src-portal,/hcm/careersite,/hcm/outbound";

    private final List<String> ids, hidden;

    public ParkedModules(@Value("${alphavyne.module.parked:" + DEFAULTS + "}") String list, @Value("${alphavyne.nav.hidden:" + HIDDEN_DEFAULTS + "}") String hiddenList) {
        this.ids = split(list);
        this.hidden = split(hiddenList);
    }

    private static List<String> split(String list) {
        return Arrays.stream(list == null ? new String[0] : list.split(",")).map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).distinct().toList();
    }

    public List<String> ids() { return ids; }

    /** Navigation hidden by configuration (presentation only; the endpoints stay and stay permission-checked). */
    public List<String> hiddenNavigation() { return hidden; }

    public boolean isHidden(String navKey) {
        if (navKey == null) return false;
        String k = navKey.toLowerCase(Locale.ROOT);
        return hidden.contains(k) || hidden.contains(k.startsWith("/") ? k.substring(1) : "/" + k);
    }

    public boolean isParked(String moduleId) { return moduleId != null && ids.contains(moduleId.toLowerCase(Locale.ROOT)); }

    public String message() { return MESSAGE; }
}
