package com.alphaxine.alphavyne.pp.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.pp.api.PpPermissions;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class PpModuleConfig {
    @Bean
    public ModuleDescriptor ppModuleTile() {
        return new ModuleDescriptor("pp", "Production Planning (PP)", "MRP, planned orders, production orders with component issue, confirmation, receipt and settlement", "/pp", PpPermissions.MODULE_ACCESS, 80);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String OVERDELIVERY_BP = "pp.receipt.overdelivery_bp", BLOCK_UNPLANNED = "pp.issue.block_unplanned",
                REQUIRE_SO = "pp.mode.require_sales_order", REQUIRE_STEPS = "pp.confirm.require_steps", AUTO_REPLAN = "pp.rework.auto_replan", AUTO_NCR = "pp.rework.auto_ncr", ALERT_ROUTING = "pp.alert.routing", ALERT_ESCALATE_HOURS = "pp.alert.escalate_hours", ALERT_ESCALATION_ROLE = "pp.alert.escalation_role", ALERT_CHANNELS = "pp.alert.channels", VALIDATE_SO = "pp.mode.validate_sales_order",
                AUTO_RESERVE = "pp.reservation.auto", ALERT_OVERLOAD_BP = "pp.alert.overload_bp", ALERT_STALLED_DAYS = "pp.alert.stalled_days", ALERT_HORIZON_DAYS = "pp.alert.horizon_days",
                TERMINAL_ENABLED = "pp.terminal.enabled", REVERSAL_ENABLED = "pp.reversal.enabled", BACKFLUSH = "pp.backflush.enabled", CLOSE_ENABLED = "pp.order.close_enabled",
                MRP_EXCEPTIONS = "pp.mrp.exceptions_enabled", EXCEPTION_TOLERANCE_DAYS = "pp.mrp.exception_tolerance_days", FIRMING_ENABLED = "pp.mrp.firming_enabled", REPLAN_MRP = "pp.rework.replan_mrp",
                PLANT_DATA = "pp.mrp.plant_data_enabled", CAPACITY_PROFILE = "pp.capacity.profile_enabled", RELEASE_CHECK = "pp.release.check_mode", DELIVERY_COMPLETE = "pp.receipt.delivery_complete_enabled", UNDERDELIVERY_BP = "pp.receipt.underdelivery_bp", PRODVERSION = "pp.prodversion.enabled";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(PLANT_DATA, ValueType.BOOLEAN, "MRP: the plant-level MRP data (MRP type, controller, lot-sizing, safety stock, in-house and delivery lead times) is used; products of type ND are not planned. Off = only the product-level MRP parameters count (gap wave 4, A-2470)", false),
                    new ConfigKeySpec(CAPACITY_PROFILE, ValueType.BOOLEAN, "Scheduling: work-centre capacity profiles (machines, shifts, efficiency, queue and move time) and planned downtime documents reduce the capacity booked. Off = hours per day as before (gap wave 4, A-2471)", false),
                    new ConfigKeySpec(RELEASE_CHECK, ValueType.STRING, "Production: availability check of components when an order is released: OFF, WARN (shortages are shown on the order) or BLOCK (release refused while a component is short). Anything else is treated as BLOCK (gap wave 4, A-2472)", "OFF"),
                    new ConfigKeySpec(DELIVERY_COMPLETE, ValueType.BOOLEAN, "Production: a goods receipt can mark the delivery complete (nothing more expected) within the under-delivery tolerance, and an order cannot be completed technically below that tolerance unless it was marked. Off = as before (gap wave 4, A-2473)", false),
                    new ConfigKeySpec(UNDERDELIVERY_BP, ValueType.NUMBER, "Production: a delivery may be marked complete when the received quantity is at least the order quantity less this many basis points (0 = the full quantity)", 0L),
                    new ConfigKeySpec(PRODVERSION, ValueType.BOOLEAN, "Production: an order takes its bill of material and routing from the production version that matches the product, plant, lot size and date. Off = the BOM and routing valid on the order date (gap wave 4, A-2474)", false),
                    new ConfigKeySpec(OVERDELIVERY_BP, ValueType.NUMBER, "Production: finished goods may be received up to this many basis points above the order quantity (0 = exactly the order quantity)", 0L),
                    new ConfigKeySpec(BLOCK_UNPLANNED, ValueType.BOOLEAN, "Production: refuse issuing a component that is not on the production order", true),
                    new ConfigKeySpec(REQUIRE_SO, ValueType.BOOLEAN, "Production: an order made to order, engineered to order or configured to order must name its sales order", true),
                    new ConfigKeySpec(REQUIRE_STEPS, ValueType.BOOLEAN, "Production: an operation can only be confirmed when the required steps of its released work instruction are recorded", true),
                    new ConfigKeySpec(AUTO_REPLAN, ValueType.BOOLEAN, "Production: scrap reported on an order opens a replacement planned order, and rework opens a scheduled rework order", true),
                    new ConfigKeySpec(ALERT_OVERLOAD_BP, ValueType.NUMBER, "Alerts: raise an overload alert when a work centre's booked load exceeds this share of its capacity on a day (basis points; 10000 = 100%)", 10000L),
                    new ConfigKeySpec(VALIDATE_SO, ValueType.BOOLEAN, "Production: the sales order named on a made-to-order, engineered-to-order or configured-to-order order must have an open line for the product in the plant (checked through Sales)", true),
                    new ConfigKeySpec(ALERT_ROUTING, ValueType.STRING, "Alerts: who is told, per rule (RULE=role,role;RULE=role). Roles are addresses for the notification channels, not user names", "OVERLOAD=pp_planner,pp_supervisor;LATE=pp_planner,pp_supervisor;STALLED=pp_supervisor;SHORTAGE=pp_planner;REWORK_OPEN=pp_supervisor"),
                    new ConfigKeySpec(ALERT_ESCALATE_HOURS, ValueType.NUMBER, "Alerts: an alert not acknowledged after this many hours is escalated to the escalation role", 4L),
                    new ConfigKeySpec(ALERT_ESCALATION_ROLE, ValueType.STRING, "Alerts: role told when an alert is escalated", "pp_manager"),
                    new ConfigKeySpec(ALERT_CHANNELS, ValueType.STRING, "Alerts: notification channels used (comma-separated names of registered channels; LOG records the notification in the alert; e-mail/SMS/push channels need a provider adapter, A-320)", "LOG"),
                    new ConfigKeySpec(AUTO_RESERVE, ValueType.BOOLEAN, "Production: releasing an order reserves its component quantities in Materials (stock not already earmarked for other cost objects; any shortfall is shown on the order). Off = a planner reserves by hand", false),
                    new ConfigKeySpec(AUTO_NCR, ValueType.BOOLEAN, "Production: a defect reported on an order opens a non-conformance report in Quality Management unless one is typed in", true),
                    new ConfigKeySpec(ALERT_STALLED_DAYS, ValueType.NUMBER, "Alerts: an order released or in progress without any change for this many days is stalled", 2L),
                    new ConfigKeySpec(ALERT_HORIZON_DAYS, ValueType.NUMBER, "Alerts: working days ahead that the overload check looks at", 5L),
                    new ConfigKeySpec(TERMINAL_ENABLED, ValueType.BOOLEAN, "Shop floor: the terminal (scan an order or operation, start and stop an operation clock, queue per work centre) is available. Off = the terminal endpoints and the clock actions refuse (wave 9b, PP-004, A-906)", false),
                    new ConfigKeySpec(REVERSAL_ENABLED, ValueType.BOOLEAN, "Production: a confirmation or a component issue can be reversed (FI reverses the original posting; separate permission pp.prodorder.reverse). Off = refused (wave 9b, A-901)", false),
                    new ConfigKeySpec(BACKFLUSH, ValueType.BOOLEAN, "Production: receiving finished goods first issues the components pro rata to the received share (backflush). Off = components are issued by hand (wave 9b, A-900)", false),
                    new ConfigKeySpec(CLOSE_ENABLED, ValueType.BOOLEAN, "Production: a settled order can be closed (business completion; nothing can be booked on it afterwards). Off = the close action is refused (wave 9b, A-905)", false),
                    new ConfigKeySpec(MRP_EXCEPTIONS, ValueType.BOOLEAN, "MRP: a run also lists exception messages for existing supply (reschedule in, reschedule out, cancel); it never changes an order (wave 9b, A-904)", false),
                    new ConfigKeySpec(EXCEPTION_TOLERANCE_DAYS, ValueType.NUMBER, "MRP: supply dated within this many calendar days of the need date raises no reschedule message", 0L),
                    new ConfigKeySpec(FIRMING_ENABLED, ValueType.BOOLEAN, "MRP: a planner can firm a planned order; a firmed order is kept by later runs and counted as supply. Off = the firm action is refused (wave 9b, A-904)", false),
                    new ConfigKeySpec(REPLAN_MRP, ValueType.BOOLEAN, "Production: a defect reported on an order re-runs MRP for its plant afterwards, so replacement supply is planned at once. Off = only the replacement planned order is opened (wave 9b, A-903)", false));
        }
    }
}
