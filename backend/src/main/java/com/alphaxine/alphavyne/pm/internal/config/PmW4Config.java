package com.alphaxine.alphavyne.pm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.pm.api.PmW4;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of Plant Maintenance. All off by default: with every one off, documents, costs and reports behave exactly as before the wave. */
@Component
public class PmW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PmW4.CFG_MASTER, ValueType.BOOLEAN, "Equipment master (PM-R01): the category, planner group and work centre of equipment must exist in the configured lists, a category may require a serial number and a warranty date, and a warranty date must not precede the acquisition date. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_INSTALL, ValueType.BOOLEAN, "Install and dismantle (PM-R02): equipment is installed into a functional location or higher-level equipment and dismantled again; every step is kept in the equipment's installation history. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_CLASSES, ValueType.BOOLEAN, "Classification (PM-R05): equipment may carry a class and characteristics, checked against the class and searchable. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_BOM, ValueType.BOOLEAN, "Equipment bill of material (PM-R06, PM-R45): the spare-part structure of equipment, spares added to an order from it, where-used of a spare. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_WARRANTY, ValueType.BOOLEAN, "Warranty check (PM-R07): a notification or order for equipment still under warranty is marked and shows the warranty reference. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_MEASURING, ValueType.BOOLEAN, "Measuring points and measurement documents (PM-R08, PM-R09): several points per equipment, counter overflow and replacement, valuation codes, automatic notification. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_TASKLISTS, ValueType.BOOLEAN, "Task lists (PM-R10): operations and components kept once and copied onto plans and orders. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_CATALOGS, ValueType.BOOLEAN, "Catalogues (PM-R12): damage, cause, object part and activity codes on notifications and orders, failure analysis by code. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_REQUIRE_CODES, ValueType.BOOLEAN, "A notification cannot be closed and an order cannot be completed without a damage and a cause code. Needs pm.w4.catalogs_enabled. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_NOTIF_EXT, ValueType.BOOLEAN, "Notification extensions (PM-R25, PM-R26, PM-R27): activity reports, breakdown start and end with the duration, effect on operation, postponing. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_SLA, ValueType.BOOLEAN, "Response times (PM-R27): the required start and end of a notification follow the rule of its priority (reference data), and overdue notifications are reported for escalation. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_OPERATIONS, ValueType.BOOLEAN, "Order operations (PM-R31, R35): operations with work centre, planned work and people on an order, confirmation per operation with actual start and end and final confirmation; an order cannot be completed while an operation is not finally confirmed. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_EXTRA_ITEMS, ValueType.BOOLEAN, "Non-stock and text items on an order (PM-R32): recorded for the planner and the job ticket; nothing is bought, issued or posted. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_COMPONENT_CHECK, ValueType.STRING, "Availability check on release (PM-R32): blank = no check, WARN = the shortfall is recorded on the order, REFUSE = an order whose parts are not available cannot be released. Blank by default.", ""),
                new ConfigKeySpec(PmW4.CFG_PLANNER_SCOPE, ValueType.BOOLEAN, "Authorisation by planner group (PM-R56): a notification, order or plan that names a planner group is visible only to users whose scope PLANNER_GROUP contains it (or *). Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_CALENDAR, ValueType.STRING, "Scheduling calendar (PM-R17): the code of a shared calendar whose holidays and weekly days off move a planned date to the next working day. Blank = off (weekend rule of pm.schedule.skip_weekends only).", ""),
                new ConfigKeySpec(PmW4.CFG_SHIFT, ValueType.BOOLEAN, "Shift factor (PM-R17): the next date of a calendar plan moves with a late completion by the plan's shift percentage instead of always following the completion date. Off by default.", false),
                new ConfigKeySpec(PmW4.CFG_JOB, ValueType.BOOLEAN, "Scheduled generation of due maintenance orders (PM-R58): the job pm-generate-due creates the orders every day. Also needs the job name in alphavyne.jobs.names. Off by default.", false));
    }
}
