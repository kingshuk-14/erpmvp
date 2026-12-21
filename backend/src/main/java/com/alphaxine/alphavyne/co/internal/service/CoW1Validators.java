package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Business rules of the wave 1 Controlling reference kinds. */
public final class CoW1Validators {
    private CoW1Validators() {}

    /**
     * CO-075: with co.costrate.change_control on, a cost rate changes only through an approved master data change request (a second person applies it); a new rate may also come in by import and an import can be rolled back.
     * Switched off (default) the validator says nothing.
     */
    @Component
    public static class CostRateValidator implements RefValidator {
        private final ConfigApi config;

        public CostRateValidator(ConfigApi config) { this.config = config; }

        @Override public String module() { return "co"; }

        @Override public String kind() { return CoDocTypes.COST_RATE; }

        @Override public List<String> validate(Ctx cx) {
            if (!config.bool(CoW1.CFG_COSTRATE_CONTROL, "*")) return List.of();
            String s = cx.source();
            if (s != null && (s.startsWith("CHANGE_REQUEST:") || s.startsWith("IMPORT_ROLLBACK:") || (cx.creating() && s.startsWith("IMPORT:")))) return List.of();
            return List.of("Change control is on (" + CoW1.CFG_COSTRATE_CONTROL + "): cost rates cannot be changed directly. Raise a master data change request (kind COST_RATE); a second person approves and applies it.");
        }
    }
}
