package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.privacy.api.OpsDrillTypes;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Rules of the drill log (PLATFORM-128, 129): switch, date not in the future, findings unless it passed, sign-off by a second person. Plus the System page indicator for the age of the last signed-off passing drill. */
@Component
public class OpsDrillHook implements DocHook, SystemIndicator {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public OpsDrillHook(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    @Override public String module() { return OpsDrillTypes.MODULE; }
    @Override public String kind() { return OpsDrillTypes.DRILL; }

    private void require() { if (!config.bool(OpsDrillTypes.DRILLS_ENABLED, "*")) throw new PlatformException.Conflict("The drill log is switched off (" + OpsDrillTypes.DRILLS_ENABLED + ")."); }

    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
        require();
        List<String> errors = new ArrayList<>();
        if (LocalDate.parse(Data.str(d.data(), "heldOn")).isAfter(LocalDate.now(clock))) errors.add("A drill cannot be held in the future.");
        String res = Data.str(d.data(), "result"), f = Data.str(d.data(), "findings");
        if (!"PASSED".equals(res) && (f == null || f.isBlank())) errors.add("Describe the findings and the follow-up when the drill did not pass cleanly.");
        for (String k : new String[] {"rpoMinutes", "rtoMinutes"}) if (d.data().get(k) != null && Data.lng(d.data(), k) < 0) errors.add(k + " cannot be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return creating ? d.put("recordedBy", by.username()) : d;
    }

    @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        require();
        if (!"signoff".equals(action)) return d;
        if (by.username().equals(Data.str(d.data(), "recordedBy"))) throw new PlatformException.Forbidden("A drill is signed off by someone other than the person who recorded it.");
        return d.put("signedOffBy", by.username());
    }

    @Override public List<Indicator> indicators() {
        long max = config.number(OpsDrillTypes.DRILL_MAX_AGE, "*");
        if (max <= 0 || !config.bool(OpsDrillTypes.DRILLS_ENABLED, "*")) return List.of();
        LocalDate last = null;
        for (Doc d : stores.of(OpsDrillTypes.MODULE).list(RecordStore.Query.of(OpsDrillTypes.DRILL).status("SIGNED_OFF").limit(2000)))
            if (!"FAILED".equals(Data.str(d.data(), "result")) && "BACKUP_RESTORE".equals(Data.str(d.data(), "drillType"))) { LocalDate h = LocalDate.parse(Data.str(d.data(), "heldOn")); if (last == null || h.isAfter(last)) last = h; }
        long age = last == null ? -1 : ChronoUnit.DAYS.between(last, LocalDate.now(clock));
        Severity sev = last == null || age > max ? Severity.WARNING : Severity.OK;
        return List.of(new Indicator("ops.drill.backup_restore_age_days", "Days since the last signed-off passing backup-restore drill (-1 = none)", age, sev, "Hold a restore drill (ops/restore-drill.sh), record it under Admin > Drills and have a second person sign it off."));
    }
}
