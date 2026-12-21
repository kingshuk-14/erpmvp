package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import java.util.List;
import org.springframework.stereotype.Component;

/** PLATFORM-039: number ranges that are close to exhaustion are shown on the System page before the first document fails. */
@Component
public class NumberingIndicator implements SystemIndicator {
    private final NumberRangeStore store;
    private final ConfigApi config;

    public NumberingIndicator(NumberRangeStore store, ConfigApi config) { this.store = store; this.config = config; }

    /** Percent of the range already handed out (0-100). */
    static long usedPercent(NumberRange r) {
        if (r.maxValue() <= 0) return 0;
        return Math.min(100, Math.max(0, (r.nextValue() - 1) * 100 / r.maxValue()));
    }

    @Override public List<Indicator> indicators() {
        long warn = config.number(NumberingConfigKeys.WARN, "*"), crit = config.number(NumberingConfigKeys.CRITICAL, "*");
        long near = 0, worst = 0;
        String worstKey = "";
        for (NumberRange r : store.list()) {
            if (!r.active()) continue;
            long u = usedPercent(r);
            if (u > worst) { worst = u; worstKey = r.objectKey() + "/" + r.scope(); }
            if (warn > 0 && u >= warn) near++;
        }
        Severity sev = crit > 0 && worst >= crit ? Severity.CRITICAL : warn > 0 && worst >= warn ? Severity.WARNING : Severity.OK;
        return List.of(new Indicator("numbering.ranges.near_exhaustion", "Number ranges close to exhaustion", near, sev,
                "Extend the maximum of the range " + worstKey + " (" + worst + " % used) under Admin Console > Number ranges before documents stop."));
    }
}
