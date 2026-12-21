package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiscalPeriods;
import com.alphaxine.alphavyne.platform.calendar.api.FiscalCalendar;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** {@link FiscalPeriods} over the shared calendar's fiscal year variants (PLATFORM-032). */
@Component
public class FiscalPeriodLookup implements FiscalPeriods {
    public static final String VARIANT = "fi.fiscal.variant";
    private final ConfigApi config;
    private final FiscalCalendar calendar;

    public FiscalPeriodLookup(ConfigApi config, FiscalCalendar calendar) { this.config = config; this.calendar = calendar; }

    @Override public Map<String, Object> of(LocalDate date) {
        String v = config.string(VARIANT, "*");
        if (v == null || v.isBlank()) throw new PlatformException.Conflict("No fiscal year variant is chosen (" + VARIANT + "). Enter one under Module configuration (calendar) and name it there.");
        return calendar.fiscalPeriod(v.trim(), date);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(VARIANT, ValueType.STRING, "Code of the fiscal year variant (calendar module, PLATFORM-032) that Finance reads for fiscal year and period of a date. Blank = none: lookups are refused", ""));
        }
    }
}
