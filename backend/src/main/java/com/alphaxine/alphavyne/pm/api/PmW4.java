package com.alphaxine.alphavyne.pm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W4 Plant Maintenance (the gap register rows are named PM-R01.. after their line in docs/gap/PM_GAPS.csv): equipment master data, equipment BOM, task lists, maintenance work centres and planner groups,
 * catalogues of damage and cause codes, measuring points and documents, order operations and confirmations, warranty, response times, reports. Every behaviour is behind a switch that defaults to off
 * (see {@link com.alphaxine.alphavyne.pm.internal.config.PmW4Config}); the documents and fields added here are inert until the switch is on. No posting of any kind is made by this wave.
 */
public final class PmW4 {
    private PmW4() {}

    public static final String TASKLIST = "TASKLIST", EQUIPBOM = "EQUIPBOM", MEASPOINT = "MEASPOINT", MEASDOC = "MEASDOC";
    public static final String WORKCENTRE = "MAINT_WORKCENTRE", PLANNER_GROUP = "PLANNER_GROUP", CATALOG = "MAINT_CATALOG", CATEGORY = "EQUIP_CATEGORY", EQUIP_CLASS = "EQUIP_CLASS", PRIORITY_RULE = "MAINT_PRIORITY";
    public static final String[] CATALOGS = {"DAMAGE", "CAUSE", "OBJECT_PART", "ACTIVITY", "TASK", "VALUATION"};
    public static final String SCOPE_PLANNER_GROUP = "PLANNER_GROUP";

    public static final String CFG_MASTER = "pm.w4.master_enabled", CFG_INSTALL = "pm.w4.install_history_enabled", CFG_BOM = "pm.w4.equipment_bom_enabled", CFG_TASKLISTS = "pm.w4.tasklists_enabled", CFG_OPERATIONS = "pm.w4.operations_enabled",
            CFG_CATALOGS = "pm.w4.catalogs_enabled", CFG_REQUIRE_CODES = "pm.w4.require_codes", CFG_NOTIF_EXT = "pm.w4.notification_ext_enabled", CFG_SLA = "pm.w4.response_times_enabled", CFG_WARRANTY = "pm.w4.warranty_check_enabled",
            CFG_MEASURING = "pm.w4.measuring_enabled", CFG_COMPONENT_CHECK = "pm.w4.component_check", CFG_EXTRA_ITEMS = "pm.w4.extra_items_enabled", CFG_PLANNER_SCOPE = "pm.w4.planner_group_scope", CFG_CALENDAR = "pm.w4.schedule_calendar",
            CFG_SHIFT = "pm.w4.shift_factor_enabled", CFG_JOB = "pm.w4.generate_due_job_enabled", CFG_CLASSES = "pm.w4.classification_enabled";

    // transition and read permissions of the new documents (declared through the document types; the codes below are for the controller)
    public static final String P_EQ_INSTALL = "pm.equipment.install", P_ORD_OPERATE = "pm.maintorder.operate", P_NOT_POSTPONE = "pm.notification.postpone", P_NOT_CODE = "pm.notification.code";
    public static final String P_REPORT = "pm.w4.report", P_ORDER_PRINT = "pm.w4.print", P_WHERE_USED = "pm.w4.whereused", P_SEARCH = "pm.w4.search", P_SETTLE_RUN = "pm.w4.settlerun", P_CAPACITY = "pm.w4.capacity";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_REPORT, "Run the maintenance KPI, failure analysis, backlog, response-time and planned-versus-actual cost reports"), new PermissionDef(P_ORDER_PRINT, "Print a work order, job ticket or pick list of a maintenance order"),
                new PermissionDef(P_WHERE_USED, "Run the where-used list of a spare part in the equipment bills of material"), new PermissionDef(P_SEARCH, "Search equipment by class characteristic and read the history of a piece of equipment"),
                new PermissionDef(P_SETTLE_RUN, "Run the mass close (settlement) of completed maintenance orders"), new PermissionDef(P_CAPACITY, "View the load of the maintenance work centres against their capacity"));
    }

    private static List<Field> codeParams(boolean activity) {
        List<Field> f = new java.util.ArrayList<>(List.of(Field.ref("damageCode", "Damage code", false, CATALOG), Field.ref("causeCode", "Cause code", false, CATALOG), Field.ref("objectPartCode", "Object part code", false, CATALOG)));
        if (activity) f.add(Field.ref("activityCode", "Activity code", false, CATALOG));
        return f;
    }

    private static List<Field> itemParams() {
        return List.of(Field.enumOf("itemKind", "Kind", true, "NON_STOCK", "TEXT"), new Field("text", "Description", Type.TEXT, true), new Field("qty", "Quantity", Type.QTY, false), new Field("estimatedValue", "Estimated value in minor units (information only; nothing is bought or posted)", Type.MONEY, false));
    }

    private static Field planner() { return Field.ref("plannerGroup", "Planner group (routes notifications and orders; limits who may see them when the planner-group scope is on)", false, PLANNER_GROUP); }

    // ---- additions to the documents Plant Maintenance already has -----------------------------------------------------------------------------------

    /** PM-R01, R02, R05, R07: the equipment master (all optional; the checks are made only while the switches are on). */
    public static DocType equipment(DocType t) {
        return t.withField(Field.ref("categoryCode", "Equipment category (configured list; the free-text category above is kept for old records)", false, CATEGORY)).withField(new Field("manufacturer", "Manufacturer", Type.TEXT, false))
                .withField(new Field("modelNumber", "Model number", Type.TEXT, false)).withField(new Field("constructionYear", "Year of construction", Type.NUMBER, false))
                .withField(new Field("acquisitionValue", "Acquisition value in minor units of the currency below (information only; no link to a fixed asset)", Type.MONEY, false)).withField(new Field("acquisitionCurrency", "Currency of the acquisition value", Type.CURRENCY, false))
                .withField(new Field("acquisitionDate", "Acquisition date", Type.DATE, false)).withField(Field.enumOf("abcIndicator", "Criticality (ABC indicator)", false, "A", "B", "C")).withField(planner())
                .withField(Field.ref("workCentre", "Main work centre", false, WORKCENTRE)).withField(new Field("planningPlant", "Planning plant (when it differs from the plant the equipment stands in)", Type.PLANT, false))
                .withField(Field.ref("classCode", "Class (for the characteristics below)", false, EQUIP_CLASS)).withField(new Field("characteristics", "Characteristics, one NAME=value per line (checked against the class)", Type.TEXTAREA, false))
                .withField(new Field("warrantyUntil", "Warranty or support contract valid until", Type.DATE, false)).withField(new Field("warrantyRef", "Warranty or contract reference", Type.TEXT, false)).withField(new Field("warrantyTerms", "What the warranty covers", Type.TEXT, false))
                .withTransition(new Transition("install", "Install at a location or into other equipment (history is kept)", List.of("ACTIVE"), "ACTIVE", P_EQ_INSTALL, false,
                        List.of(Field.doc("functionalLocation", "Functional location", false, PmDocTypes.FUNCLOC), Field.doc("parent", "Higher-level equipment", false, PmDocTypes.EQUIPMENT), new Field("date", "Date (blank = today)", Type.DATE, false), new Field("note", "Note", Type.TEXT, false))))
                .withTransition(new Transition("dismantle", "Dismantle (remove from its location and higher-level equipment; history is kept)", List.of("ACTIVE"), "ACTIVE", P_EQ_INSTALL, false, List.of(new Field("date", "Date (blank = today)", Type.DATE, false), new Field("reason", "Reason", Type.TEXT, false))));
    }

    /** PM-R26, R27, R25, R12: notification fields, the postponed status and coding. */
    public static DocType notification(DocType t) {
        return t.withField(new Field("breakdownStart", "Breakdown started (ISO date and time)", Type.TEXT, false)).withField(new Field("breakdownEnd", "Breakdown ended (ISO date and time)", Type.TEXT, false))
                .withField(Field.enumOf("effectOnOperation", "Effect on operation", false, "NONE", "REDUCED", "STOPPED")).withField(Field.doc("functionalLocation", "Reference object: functional location", false, PmDocTypes.FUNCLOC))
                .withField(new Field("requiredStart", "Required start (from the response-time rule)", Type.DATE, false)).withField(new Field("requiredEnd", "Required end (from the response-time rule)", Type.DATE, false)).withField(planner())
                .withField(Field.ref("damageCode", "Damage code", false, CATALOG)).withField(Field.ref("causeCode", "Cause code", false, CATALOG)).withField(Field.ref("objectPartCode", "Object part code", false, CATALOG))
                .withTransition(new Transition("postpone", "Postpone", List.of("OPEN"), "POSTPONED", P_NOT_POSTPONE, false, List.of(new Field("until", "Postponed until", Type.DATE, false), new Field("reason", "Reason", Type.TEXT, true))))
                .withTransition(new Transition("resume", "Resume", List.of("POSTPONED"), "OPEN", P_NOT_POSTPONE))
                .withTransition(new Transition("code", "Code the damage, cause and object part", List.of("OPEN"), "OPEN", P_NOT_CODE, false, codeParams(false)))
                .withTransition(new Transition("code_ordered", "Code the damage, cause and object part", List.of("ORDERED"), "ORDERED", P_NOT_CODE, false, codeParams(false)));
    }

    /** PM-R31, R32, R35, R36, R38: operations, work centres, coding, planned cost. */
    public static DocType order(DocType t) {
        return t.withField(Field.doc("taskList", "Task list the operations and components came from", false, TASKLIST)).withField(planner()).withField(Field.ref("workCentre", "Main work centre", false, WORKCENTRE))
                .withTransition(new Transition("apply_tasklist", "Copy the operations and components of a task list", List.of("CREATED"), "CREATED", P_ORD_OPERATE, false, List.of(Field.doc("taskList", "Task list (released)", true, TASKLIST))))
                .withTransition(new Transition("add_bom_spares", "Add spare parts from the equipment bill of material", List.of("CREATED"), "CREATED", P_ORD_OPERATE, false, List.of(new Field("material", "Spare part (blank = every critical spare of the BOM)", Type.MATERIAL, false), new Field("qty", "Quantity (blank = the quantity of the BOM line)", Type.QTY, false))))
                .withTransition(new Transition("add_operation", "Add an operation", List.of("CREATED"), "CREATED", P_ORD_OPERATE, false, List.of(new Field("opNo", "Operation number (10, 20, ...)", Type.NUMBER, true), new Field("text", "What is done", Type.TEXT, true), Field.ref("workCentre", "Work centre", true, WORKCENTRE),
                        new Field("minutes", "Planned work in minutes", Type.QTY, true), new Field("persons", "Number of people", Type.NUMBER, false), Field.enumOf("opKind", "Internal or external", false, "INTERNAL", "EXTERNAL"))))
                .withTransition(new Transition("add_item", "Add a non-stock item or a text item", List.of("CREATED"), "CREATED", P_ORD_OPERATE, false, itemParams()))
                .withTransition(new Transition("add_item_rel", "Add a non-stock item or a text item", List.of("RELEASED"), "RELEASED", P_ORD_OPERATE, false, itemParams()))
                .withTransition(new Transition("confirm_operation", "Confirm an operation (actual start and end, final confirmation)", List.of("RELEASED"), "RELEASED", PmDocTypes.P_ORD_CONFIRM, false, List.of(new Field("opNo", "Operation number", Type.NUMBER, true), new Field("minutes", "Minutes worked (adds to the order's labour)", Type.QTY, true),
                        new Field("technician", "Technician", Type.TEXT, false), new Field("startedAt", "Started (ISO date and time)", Type.TEXT, false), new Field("endedAt", "Ended (ISO date and time)", Type.TEXT, false), Field.enumOf("finalConfirmation", "Final confirmation (no work remains on this operation)", true, "YES", "NO"),
                        new Field("travelMinutes", "Travel minutes (recorded; not costed)", Type.QTY, false), new Field("clientRef", "Client reference (applied once)", Type.TEXT, false))))
                .withTransition(new Transition("set_codes", "Code the damage, cause and object part", List.of("RELEASED"), "RELEASED", P_ORD_OPERATE, false, codeParams(true)))
                .withTransition(new Transition("set_codes_done", "Code the damage, cause and object part", List.of("COMPLETED"), "COMPLETED", P_ORD_OPERATE, false, codeParams(true)));
    }

    /** PM-R20 and R17: the plan gets a task list, a planner group and scheduling parameters. */
    public static DocType plan(DocType t) {
        return t.withField(Field.doc("taskList", "Task list (its operations and components go onto each generated order)", false, TASKLIST)).withField(planner())
                .withField(new Field("shiftLatePct", "Shift factor for late completion in percent (100 = the next date follows the completion date; 0 = the cycle keeps its dates)", Type.NUMBER, false));
    }

    // ---- new documents ---------------------------------------------------------------------------------------------------------------------------

    public static List<DocType> docTypes() {
        String m = PmDocTypes.MODULE;
        DocType tl = DocType.of(m, TASKLIST, "Task list").prefix("TLS").statuses("DRAFT", "RELEASED", "RETIRED").editable("DRAFT").company(null).plant(null).date(null).currency(null)
                .field(new Field("title", "Title", Type.TEXT, true)).field(Field.enumOf("taskType", "Task list for", true, "GENERAL", "EQUIPMENT", "CATEGORY")).field(Field.doc("equipment", "Equipment (EQUIPMENT task lists)", false, PmDocTypes.EQUIPMENT))
                .field(Field.ref("category", "Equipment category (CATEGORY task lists)", false, CATEGORY)).field(planner()).field(new Field("note", "Note", Type.TEXT, false))
                .line(Field.enumOf("lineType", "Line is", true, "OPERATION", "COMPONENT")).line(new Field("opNo", "Operation number (operations)", Type.NUMBER, false)).line(new Field("text", "What is done / description", Type.TEXT, false))
                .line(Field.ref("workCentre", "Work centre (operations)", false, WORKCENTRE)).line(new Field("minutes", "Planned work in minutes (operations)", Type.QTY, false)).line(new Field("persons", "Number of people (operations)", Type.NUMBER, false))
                .line(Field.enumOf("opKind", "Internal or external", false, "INTERNAL", "EXTERNAL")).line(new Field("material", "Spare part (components)", Type.MATERIAL, false)).line(new Field("qty", "Quantity (components)", Type.QTY, false)).line(new Field("uom", "Unit", Type.UOM, false))
                .transition(new Transition("release", "Release", List.of("DRAFT"), "RELEASED", "pm.tasklist.release")).transition(new Transition("retire", "Retire", List.of("RELEASED"), "RETIRED", "pm.tasklist.release")).build();
        DocType bom = DocType.of(m, EQUIPBOM, "Equipment bill of material").prefix("EBM").statuses("DRAFT", "ACTIVE", "RETIRED").editable("DRAFT").company(null).plant(null).date(null).currency(null)
                .field(Field.doc("equipment", "Equipment", true, PmDocTypes.EQUIPMENT)).field(new Field("title", "Title", Type.TEXT, true)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Spare part", Type.MATERIAL, true)).line(new Field("qty", "Quantity per equipment", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false)).line(new Field("assembly", "Assembly or position", Type.TEXT, false))
                .line(new Field("critical", "Critical spare (kept in stock)", Type.BOOL, false)).line(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("activate", "Activate (the previous active BOM of the equipment is retired)", List.of("DRAFT"), "ACTIVE", "pm.equipbom.activate")).transition(new Transition("retire", "Retire", List.of("ACTIVE"), "RETIRED", "pm.equipbom.activate")).build();
        DocType mp = DocType.of(m, MEASPOINT, "Measuring point or counter").prefix("MPT").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).plant(null).date(null).currency(null).optionalLines()
                .field(Field.doc("equipment", "Equipment", true, PmDocTypes.EQUIPMENT)).field(new Field("name", "Name (for example CPU temperature, page counter)", Type.TEXT, true)).field(Field.enumOf("pointKind", "Kind", true, "COUNTER", "MEASUREMENT")).field(new Field("unit", "Unit", Type.TEXT, false))
                .field(new Field("counterMax", "Largest value the counter shows before it starts again at zero (counters; blank = no overflow)", Type.QTY, false))
                .transition(new Transition("replace_counter", "Replace the counter (the total carries on)", List.of("ACTIVE"), "ACTIVE", "pm.measpoint.replace", false, List.of(new Field("newStart", "Reading of the new counter when fitted", Type.QTY, true), new Field("reason", "Reason", Type.TEXT, false))))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", "pm.measpoint.replace")).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", "pm.measpoint.replace")).build();
        DocType md = DocType.of(m, MEASDOC, "Measurement document").prefix("MSD").statuses("RECORDED").initial("RECORDED").editable().company(null).plant(null).date("readAt").currency(null).optionalLines()
                .field(Field.doc("point", "Measuring point or counter", true, MEASPOINT)).field(new Field("reading", "Reading", Type.QTY, true)).field(new Field("readAt", "Read on (blank = today)", Type.DATE, false))
                .field(Field.ref("valuationCode", "Valuation code (from the catalogue)", false, CATALOG)).field(new Field("remark", "Remark", Type.TEXT, false)).build();
        return List.of(tl, bom, mp, md);
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(PmDocTypes.MODULE, WORKCENTRE, "Maintenance work centres: a trade or team with its capacity per day (replaces the free-text technician for planning)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, true), new Field("trade", "Trade or craft (for example electrician, network engineer)", Type.TEXT, false), new Field("costCentre", "Cost centre (organisation unit code; blank = the equipment's)", Type.TEXT, false),
                                new Field("capacityHoursPerDay", "Capacity in hours per working day", Type.NUMBER, true), Field.ref("plannerGroup", "Planner group", false, PLANNER_GROUP)), "maintworkcentre"),
                new RefKind(PmDocTypes.MODULE, PLANNER_GROUP, "Planner groups: who plans notifications and orders",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, false), new Field("contact", "Contact (user name or mail address)", Type.TEXT, false)), "plannergroup"),
                new RefKind(PmDocTypes.MODULE, CATALOG, "Catalogues and code groups: damage, cause, object part, activity, task and valuation codes",
                        List.of(Field.enumOf("catalog", "Catalogue", true, CATALOGS), new Field("codeGroup", "Code group (for example HARDWARE, SOFTWARE, NETWORK)", Type.TEXT, false), new Field("name", "Text", Type.TEXT, true),
                                Field.enumOf("severity", "Severity of a valuation code", false, "OK", "WARN", "ALARM"), new Field("notify", "A measurement with this valuation code raises a notification", Type.BOOL, false)), "maintcatalog"),
                new RefKind(PmDocTypes.MODULE, CATEGORY, "Equipment categories (laptop, server, printer, vehicle, ...): the configured list the free-text category is replaced by",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("equipmentClass", "Class whose characteristics apply", false, EQUIP_CLASS), new Field("requiresSerial", "A serial number is required", Type.BOOL, false), new Field("requiresWarranty", "A warranty or support date is required", Type.BOOL, false),
                                new Field("itAsset", "IT asset (for reports)", Type.BOOL, false)), "equipcategory"),
                new RefKind(PmDocTypes.MODULE, EQUIP_CLASS, "Equipment classes: the characteristics equipment can be described and searched by",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("characteristics", "Characteristics, one per line as NAME:TYPE where TYPE is NUMBER, TEXT or LIST(a|b|c)", Type.TEXTAREA, true)), "equipclass"),
                new RefKind(PmDocTypes.MODULE, PRIORITY_RULE, "Response-time rules per priority: required start and end after the notification is raised, and when it escalates (the code is the priority: LOW, NORMAL, HIGH, URGENT)",
                        List.of(new Field("responseHours", "Required start within (hours)", Type.NUMBER, true), new Field("requiredEndHours", "Required end within (hours)", Type.NUMBER, true), new Field("escalateAfterHours", "Escalate when not started after (hours; 0 = never)", Type.NUMBER, false)), "maintpriority"));
    }
}
