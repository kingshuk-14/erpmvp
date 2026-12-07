package com.alphaxine.alphavyne.wm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class WmModuleConfig {
    @Bean
    public ModuleDescriptor warehouseModule() {
        return new ModuleDescriptor("wm", "Warehouse (WM)", "Storage bins and types, directed putaway, picking, barcode and RFID scanning, waves, slotting, cross-docking, live visibility and replenishment", "/wm", WmPermissions.MODULE_ACCESS, 30);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String COUNT_TOLERANCE_BP = "wm.count.tolerance_bp", COUNT_INTERVAL_DAYS = "wm.count.interval_days", SLOTTING_LOOKBACK = "wm.slotting.lookback_days",
                REPLEN_LOOKBACK = "wm.replen.lookback_days", REPLEN_LEAD_DAYS = "wm.replen.lead_time_days", REPLEN_REVIEW_DAYS = "wm.replen.review_days", REPLEN_Z_MILLI = "wm.replen.service_level_z_milli",
                REPLEN_PROVIDER = "wm.replen.provider", PICKFACE_MIN_BP = "wm.replen.pickface_min_bp", XDOCK_DWELL_HOURS = "wm.xdock.dwell_hours", XDOCK_VERIFY = "wm.xdock.verify_outbound";

        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(COUNT_TOLERANCE_BP, ValueType.NUMBER, "Cycle count: a bin whose counted quantity differs from the book by more than this (basis points of the book) needs a recount", 100L),
                    new ConfigKeySpec(COUNT_INTERVAL_DAYS, ValueType.NUMBER, "Cycle count: a bin not counted for this many days is proposed for counting", 30L),
                    new ConfigKeySpec(SLOTTING_LOOKBACK, ValueType.NUMBER, "Slotting: days of confirmed picks analysed", 90L),
                    new ConfigKeySpec(REPLEN_LOOKBACK, ValueType.NUMBER, "Replenishment: days of confirmed picks used as demand history", 28L),
                    new ConfigKeySpec(REPLEN_LEAD_DAYS, ValueType.NUMBER, "Replenishment: replenishment lead time in days", 7L),
                    new ConfigKeySpec(REPLEN_REVIEW_DAYS, ValueType.NUMBER, "Replenishment: review period in days (order-up-to level covers lead time plus review period)", 7L),
                    new ConfigKeySpec(REPLEN_Z_MILLI, ValueType.NUMBER, "Replenishment: service-level factor z in thousandths (1645 = about 95 % service)", 1645L),
                    new ConfigKeySpec(REPLEN_PROVIDER, ValueType.STRING, "Replenishment: demand forecast provider (BASELINE = built-in statistics; STUB = built-in trend-weighted average, not a trained model)", "BASELINE"),
                    new ConfigKeySpec(PICKFACE_MIN_BP, ValueType.NUMBER, "Replenishment: a fixed pick-face bin at or below this share of its capacity (basis points) is refilled from reserve bins", 3000L),
                    new ConfigKeySpec(XDOCK_VERIFY, ValueType.BOOLEAN, "Cross-dock: the outbound reference must be a delivery or sales order that exists in Sales (switch off where deliveries are not kept in this system)", true),
                    new ConfigKeySpec(XDOCK_DWELL_HOURS, ValueType.NUMBER, "Cross-dock: an allocated cross-dock whose dock-to-dock task is still open after this many hours is reported as overdue (0 = no limit)", 24L));
        }
    }
}
