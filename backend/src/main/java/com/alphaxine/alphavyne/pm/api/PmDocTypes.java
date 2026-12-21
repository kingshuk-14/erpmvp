package com.alphaxine.alphavyne.pm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Plant maintenance documents: equipment hierarchy, preventive plans, notifications, maintenance orders with spares and labour (PM-001, 002, 004, 006, 007 basics). */
@Component
public class PmDocTypes implements DocTypeProvider {
    public static final String MODULE = "pm";
    public static final String EQUIPMENT = "EQUIPMENT", PLAN = "MAINTPLAN", NOTIFICATION = "NOTIFICATION", ORDER = "MAINTORDER", STATINSPECTION = "STATINSPECTION", INSPECTION_REQUIREMENT = "INSPECTION_REQUIREMENT", SENSORPROFILE = "SENSORPROFILE", SENSORREADING = "SENSORREADING", FUNCLOC = "FUNCLOC", STRATEGY = "MAINTSTRATEGY", SENSORAGG = "SENSORAGG", EQUIP_TEMPLATE = "EQUIP_TEMPLATE";
    public static final String[] PLAN_KINDS = {"CALENDAR", "METER"}, PRIORITIES = {"LOW", "NORMAL", "HIGH", "URGENT"}, NOTIFICATION_TYPES = {"BREAKDOWN", "REQUEST", "ACTIVITY"};
    public static final String P_EQ_METER = "pm.equipment.meter", P_ORD_RELEASE = "pm.maintorder.release", P_ORD_ISSUE = "pm.maintorder.issue", P_ORD_CONFIRM = "pm.maintorder.confirm", P_ORD_COMPLETE = "pm.maintorder.complete",
            P_ORD_SETTLE = "pm.maintorder.settle", P_ORD_CANCEL = "pm.maintorder.cancel", P_NOT_WORK = "pm.notification.work", P_FLOW = "pm.flow.create", P_CAL_READ = "pm.calibration.read", P_COMPLIANCE_READ = "pm.compliance.read", P_RELIABILITY_READ = "pm.reliability.read", P_ORD_FIELD = "pm.maintorder.confirm", P_SENSOR_INGEST = "pm.sensor.ingest", P_PREDICTIVE_READ = "pm.predictive.read", P_SPARES_READ = "pm.spares.read", P_FROM_TEMPLATE = "pm.equipment.from_template", P_SCHEDULE_READ = "pm.schedule.read", P_SENSOR_ROLLUP = "pm.sensor.rollup", P_STRATEGY_ACTIVATE = "pm.maintstrategy.activate", P_SPARES_REORDER = "pm.spares.reorder";

    @Override
    public List<DocType> docTypes() {
        DocType eq = DocType.of(MODULE, EQUIPMENT, "Equipment").prefix("EQ").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").plant("plant").date(null).currency(null)
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(Field.doc("parent", "Part of (higher-level equipment)", false, EQUIPMENT)).field(new Field("costCentre", "Cost centre that carries the maintenance cost (organisation unit code)", Type.TEXT, true))
                .field(new Field("category", "Category (for example pump, press, vehicle)", Type.TEXT, false)).field(new Field("location", "Location", Type.TEXT, false)).field(new Field("serial", "Serial number", Type.TEXT, false))
                .field(new Field("meterUnit", "Meter unit (hours, km, cycles)", Type.TEXT, false))
                .field(new Field("jurisdiction", "Jurisdiction code for statutory inspections (free text agreed with your compliance owner, for example a state or country code)", Type.TEXT, false))
                .field(new Field("calibrationRequired", "Test or measurement instrument that needs calibration", Type.BOOL, false)).field(new Field("calibrationIntervalDays", "Calibration interval in days", Type.NUMBER, false))
                .field(Field.doc("functionalLocation", "Installed at (functional location)", false, FUNCLOC)).field(new Field("template", "Created from equipment template", Type.TEXT, false))
                .field(new Field("twinId", "Digital-twin identifier (external system, for predictive-maintenance scoping)", Type.TEXT, false))
                .field(new Field("supplier", "Supplier (vendor) of the equipment; shared with Sourcing for the supplier 360 view", Type.PARTNER, false))
                .transition(new Transition("record_meter", "Record a meter reading", List.of("ACTIVE"), "ACTIVE", P_EQ_METER, false, List.of(new Field("reading", "Meter reading", Type.QTY, true), new Field("date", "Date of the reading (blank = today; for readings entered late)", Type.DATE, false))))
                .transition(new Transition("deactivate", "Take out of service", List.of("ACTIVE"), "INACTIVE", P_EQ_METER))
                .transition(new Transition("activate", "Put back in service", List.of("INACTIVE"), "ACTIVE", P_EQ_METER)).build();
        DocType plan = DocType.of(MODULE, PLAN, "Maintenance plan").prefix("MP").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null).optionalLines()
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(new Field("description", "Task", Type.TEXT, true)).field(Field.enumOf("kind", "Triggered by", true, PLAN_KINDS))
                .field(Field.doc("strategy", "Maintenance strategy (packages of different cycles; its smallest cycle replaces the interval below)", false, STRATEGY))
                .field(new Field("intervalDays", "Interval in days (calendar-based)", Type.NUMBER, false)).field(new Field("intervalMeter", "Interval in meter units (meter-based)", Type.QTY, false))
                .field(new Field("lastDoneDate", "Last done on (or commissioning date)", Type.DATE, false)).field(new Field("lastDoneMeter", "Meter reading when last done", Type.QTY, false))
                .field(new Field("storageLocation", "Storage location of the spares", Type.TEXT, false)).field(Field.enumOf("priority", "Priority", false, PRIORITIES))
                .line(new Field("material", "Spare part", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_EQ_METER)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_EQ_METER)).build();
        DocType not = DocType.of(MODULE, NOTIFICATION, "Maintenance notification").prefix("MN").statuses("OPEN", "POSTPONED", "ORDERED", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).date(null).currency(null)
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(Field.enumOf("type", "Type (ACTIVITY = work done without a prior notification; needs pm.w4.notification_ext_enabled)", true, NOTIFICATION_TYPES)).field(new Field("description", "What is wrong", Type.TEXTAREA, true))
                .field(Field.enumOf("priority", "Priority", true, PRIORITIES)).field(new Field("reportedBy", "Reported by", Type.TEXT, false))
                .field(new Field("source", "Raised by (PREDICTIVE for sensor alerts)", Type.TEXT, false)).field(new Field("alertKey", "Alert key (equipment, measure, level)", Type.TEXT, false)).field(new Field("evidence", "Evidence from the sensor rules and model", Type.TEXTAREA, false))
                .transition(new Transition("order", "Link the maintenance order", List.of("OPEN"), "ORDERED", P_NOT_WORK, false, List.of(Field.doc("order", "Maintenance order", true, ORDER))))
                .transition(new Transition("close", "Close with root cause", List.of("OPEN", "ORDERED"), "CLOSED", P_NOT_WORK, false, List.of(new Field("rootCause", "Root cause", Type.TEXT, true), new Field("remedy", "What was done", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_NOT_WORK)).build();
        DocType ord = DocType.of(MODULE, ORDER, "Maintenance order").prefix("MO").statuses("CREATED", "RELEASED", "COMPLETED", "SETTLED", "CANCELLED").initial("CREATED").editable("CREATED").plant("plant").date("plannedDate").currency(null).optionalLines()
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location of the spares", Type.TEXT, false))
                .field(Field.enumOf("type", "Type", true, "PREVENTIVE", "BREAKDOWN", "CORRECTIVE", "CALIBRATION")).field(new Field("description", "Work to do", Type.TEXT, true)).field(new Field("plannedDate", "Planned for", Type.DATE, true))
                .field(Field.doc("notification", "Notification", false, NOTIFICATION)).field(Field.doc("plan", "Maintenance plan", false, PLAN))
                .field(new Field("maintPackage", "Strategy package of this call", Type.TEXT, false)).field(new Field("callNo", "Call number of the plan", Type.NUMBER, false))
                .field(new Field("checklist", "Checklist (one step per line; ticked off on site, also on a phone)", Type.TEXTAREA, false))
                .line(new Field("material", "Spare part", Type.MATERIAL, true)).line(new Field("qty", "Planned quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false))
                .transition(new Transition("release", "Release", List.of("CREATED"), "RELEASED", P_ORD_RELEASE))
                .transition(new Transition("issue_parts", "Issue the spare parts", List.of("RELEASED"), "RELEASED", P_ORD_ISSUE))
                .transition(new Transition("confirm_labour", "Confirm labour", List.of("RELEASED"), "RELEASED", P_ORD_CONFIRM, false, List.of(new Field("minutes", "Minutes worked", Type.QTY, true), new Field("technician", "Technician", Type.TEXT, false), new Field("clientRef", "Client reference (a phone replaying an offline entry sends the same one; it is applied once)", Type.TEXT, false))))
                .transition(new Transition("tick", "Tick a checklist step", List.of("RELEASED"), "RELEASED", P_ORD_CONFIRM, false, List.of(new Field("item", "Step number", Type.NUMBER, true), Field.enumOf("done", "Done", true, "YES", "NO"), new Field("note", "Note", Type.TEXT, false), new Field("clientRef", "Client reference", Type.TEXT, false))))
                .transition(new Transition("sign_off", "Sign off the work", List.of("RELEASED"), "RELEASED", P_ORD_COMPLETE, false, List.of(new Field("name", "Name of the person signing (typed signature)", Type.TEXT, true), new Field("clientRef", "Client reference", Type.TEXT, false))))
                .transition(new Transition("complete", "Complete", List.of("RELEASED"), "COMPLETED", P_ORD_COMPLETE, false, List.of(new Field("findings", "Findings and work done", Type.TEXT, true), new Field("meter", "Meter reading after the work", Type.QTY, false), new Field("clientRef", "Client reference", Type.TEXT, false))))
                .transition(new Transition("settle", "Settle (close the cost)", List.of("COMPLETED"), "SETTLED", P_ORD_SETTLE))
                .transition(new Transition("cancel", "Cancel (nothing issued or confirmed yet)", List.of("CREATED", "RELEASED"), "CANCELLED", P_ORD_CANCEL)).build();
        DocType insp = DocType.of(MODULE, STATINSPECTION, "Statutory or safety inspection").prefix("SI").statuses("RECORDED").initial("RECORDED").editable().company(null).date(null).currency(null)
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(Field.ref("requirement", "Inspection requirement (configuration)", true, INSPECTION_REQUIREMENT)).field(new Field("inspectedOn", "Inspected on", Type.DATE, true))
                .field(new Field("inspector", "Inspector or inspecting body", Type.TEXT, true)).field(Field.enumOf("outcome", "Outcome", true, "PASSED", "PASSED_WITH_CONDITIONS", "FAILED"))
                .field(new Field("certificateNumber", "Certificate or report number", Type.TEXT, false)).field(new Field("validUntil", "Valid until (blank = inspection date plus the requirement's interval)", Type.DATE, false)).field(new Field("notes", "Findings and conditions", Type.TEXTAREA, false)).build();
        DocType prof = DocType.of(MODULE, SENSORPROFILE, "Sensor profile").prefix("SPF").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).plant(null).date(null).currency(null)
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(new Field("measure", "Measure (for example VIBRATION, TEMPERATURE, LOAD)", Type.TEXT, true)).field(new Field("unit", "Unit", Type.TEXT, false))
                .field(new Field("warnAbove", "Warning level (alert at or above)", Type.QTY, true)).field(new Field("alarmAbove", "Alarm level (urgent alert at or above)", Type.QTY, true))
                .field(new Field("trendWindow", "Readings the trend is fitted over (3 or more; blank = 5)", Type.NUMBER, false)).field(new Field("trendSlopePerDay", "Alert when the rise per day over the window reaches this (blank = no trend rule)", Type.QTY, false))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_EQ_METER)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_EQ_METER)).build();
        DocType rd = DocType.of(MODULE, SENSORREADING, "Sensor reading").prefix("SR").statuses("RECORDED").initial("RECORDED").editable().company(null).plant(null).date(null).currency(null)
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(new Field("measure", "Measure", Type.TEXT, true)).field(new Field("value", "Value", Type.QTY, true)).field(new Field("readingAt", "Measured at (ISO time)", Type.TEXT, true)).field(new Field("source", "Source (gateway, historian)", Type.TEXT, false)).build();
        DocType fl = DocType.of(MODULE, FUNCLOC, "Functional location").prefix("FL").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE", "INACTIVE").plant("plant").date(null).currency(null).company(null).optionalLines()
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.doc("parent", "Part of (higher-level location)", false, FUNCLOC))
                .field(Field.enumOf("category", "Category", true, "SITE", "BUILDING", "FLOOR", "ROOM", "PRODUCTION_LINE", "STATION", "VEHICLE_FLEET", "ROUTE", "OTHER")).field(new Field("costCentre", "Cost centre (equipment installed here may use it)", Type.TEXT, false)).field(new Field("description", "Description", Type.TEXT, false))
                .transition(new Transition("deactivate", "Take out of use", List.of("ACTIVE"), "INACTIVE", P_EQ_METER)).transition(new Transition("activate", "Put back in use", List.of("INACTIVE"), "ACTIVE", P_EQ_METER)).build();
        DocType st = DocType.of(MODULE, STRATEGY, "Maintenance strategy").prefix("MS").statuses("DRAFT", "ACTIVE", "RETIRED").editable("DRAFT").company(null).plant(null).date(null).currency(null)
                .field(new Field("title", "Title", Type.TEXT, true)).field(Field.enumOf("basis", "Packages repeat every N", true, "DAYS", "METER"))
                .line(new Field("code", "Package code (for example 1M, 6M)", Type.TEXT, true)).line(new Field("name", "Package name", Type.TEXT, true)).line(new Field("cycle", "Cycle (days, or meter units)", Type.QTY, true))
                .line(new Field("checklist", "Checklist steps of this package (separate by ;)", Type.TEXT, false)).line(new Field("material", "Spare part for this package", Type.MATERIAL, false)).line(new Field("qty", "Spare quantity", Type.QTY, false)).line(new Field("uom", "Unit", Type.UOM, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_STRATEGY_ACTIVATE)).transition(new Transition("retire", "Retire", List.of("ACTIVE"), "RETIRED", P_STRATEGY_ACTIVATE)).build();
        DocType agg = DocType.of(MODULE, SENSORAGG, "Sensor daily aggregate").prefix("SA").statuses("RECORDED").initial("RECORDED").editable().company(null).plant(null).date("day").currency(null).optionalLines()
                .field(Field.doc("equipment", "Equipment", true, EQUIPMENT)).field(new Field("measure", "Measure", Type.TEXT, true)).field(new Field("day", "Day", Type.DATE, true)).field(new Field("count", "Readings", Type.NUMBER, true))
                .field(new Field("min", "Lowest", Type.QTY, true)).field(new Field("max", "Highest", Type.QTY, true)).field(new Field("avg", "Average", Type.QTY, true)).build();
        java.util.List<DocType> all = new java.util.ArrayList<>(List.of(PmW4.equipment(eq), PmW4.plan(plan), PmW4.notification(not), PmW4.order(ord), insp, prof, rd, fl, st, agg));
        all.addAll(PmW4.docTypes());
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        java.util.List<RefKind> all = new java.util.ArrayList<>(PmW4.refKinds());
        all.addAll(baseRefKinds());
        return all;
    }

    private List<RefKind> baseRefKinds() {
        return List.of(new RefKind(MODULE, EQUIP_TEMPLATE, "Equipment templates for facilities, fleets and plant: the attributes and first maintenance plan of a new piece of equipment",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("templateType", "Template for", true, "FACILITY", "FLEET", "PLANT", "OTHER"), new Field("category", "Category given to the equipment", Type.TEXT, true), new Field("meterUnit", "Meter unit (hours, km, cycles)", Type.TEXT, false),
                        new Field("jurisdiction", "Jurisdiction code for statutory inspections", Type.TEXT, false), new Field("calibrationRequired", "Needs calibration", Type.BOOL, false), new Field("calibrationIntervalDays", "Calibration interval in days", Type.NUMBER, false),
                        new Field("defaultTask", "First maintenance plan: task (blank = no plan)", Type.TEXT, false), Field.enumOf("defaultKind", "First plan is triggered by", false, "CALENDAR", "METER"), new Field("defaultIntervalDays", "Interval in days (calendar)", Type.NUMBER, false),
                        new Field("defaultIntervalMeter", "Interval in meter units (meter)", Type.QTY, false), new Field("strategy", "Maintenance strategy number to use instead of a fixed interval (optional)", Type.TEXT, false)), "equiptemplate"),
                new RefKind(MODULE, INSPECTION_REQUIREMENT, "Statutory and safety inspection requirements (per jurisdiction and equipment class; the rule text and interval are entered by your compliance owner)",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("jurisdiction", "Jurisdiction code (matches the equipment's jurisdiction; * = every jurisdiction)", Type.TEXT, true), new Field("equipmentClass", "Equipment class (matches the equipment category; * = every class)", Type.TEXT, true),
                        new Field("intervalDays", "Inspection interval in days", Type.NUMBER, true), new Field("warnDays", "Warn this many days before the due date", Type.NUMBER, false), new Field("authority", "Authority or inspecting body", Type.TEXT, false),
                        new Field("reference", "Reference to the rule or standard (free text, as given by your compliance owner)", Type.TEXT, false), new Field("mandatory", "Mandatory (an overdue inspection is reported as non-compliant)", Type.BOOL, false)), "inspectionrequirement"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(INSPECTION_REQUIREMENT, "DEMO-PRESSURE", java.util.Map.of("name", "Demo: periodic pressure-equipment inspection (illustrative interval, NOT a legal requirement)", "jurisdiction", "*", "equipmentClass", "pressure vessel", "intervalDays", 365L, "warnDays", 30L, "mandatory", true)));
    }
}
