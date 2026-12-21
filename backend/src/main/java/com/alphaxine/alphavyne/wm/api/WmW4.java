package com.alphaxine.alphavyne.wm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.List;

/**
 * Wave W4 Warehouse Management (rows are named WM-R01.. after their data line in docs/gap/WM_GAPS.csv): warehouse numbers, storage sections and bin master data, load check by weight and volume, putaway search sequence and
 * rules by material, removal rules (LIFO, smallest quantity first), pick differences, transfer requirements, loading confirmation with doors and staging areas, count freeze and ABC count intervals, authorisation by storage
 * type, reconciliation with book stock, monitor, KPIs and printable lists. Every behaviour is behind a switch that defaults to off (see {@link com.alphaxine.alphavyne.wm.internal.config.WmW4Config}); the fields and
 * documents added here are refused until their switch is on. No posting of any kind is made by this wave: stock in bins moves only through the existing tasks, and nothing here changes book stock.
 */
public final class WmW4 {
    private WmW4() {}

    public static final String TRANSFER_REQ = "TRANSFER_REQ", LOADING = "LOADING";
    public static final String WAREHOUSE = "WAREHOUSE", SECTION = "STORAGE_SECTION", BIN_TYPE = "BIN_TYPE", MAT_LOGISTICS = "MAT_LOGISTICS", DOCK = "DOCK";
    public static final String SCOPE_STORAGE_TYPE = "STORAGE_TYPE";

    public static final String CFG_MASTER = "wm.w4.master_enabled", CFG_LOAD = "wm.w4.load_check_enabled", CFG_PUTAWAY_RULES = "wm.w4.putaway_rules_enabled", CFG_REMOVAL_RULES = "wm.w4.removal_rules_enabled",
            CFG_PICK_DIFF = "wm.w4.pick_difference_enabled", CFG_TRANSFER_REQ = "wm.w4.transfer_requirements_enabled", CFG_LOADING = "wm.w4.loading_enabled", CFG_COUNT_FREEZE = "wm.w4.count_freeze_enabled",
            CFG_ABC_COUNT = "wm.w4.abc_count_enabled", CFG_TYPE_SCOPE = "wm.w4.storage_type_scope", CFG_STUCK_HOURS = "wm.w4.stuck_task_hours", CFG_COUNT_A = "wm.w4.count_interval_a_days", CFG_COUNT_B = "wm.w4.count_interval_b_days",
            CFG_COUNT_C = "wm.w4.count_interval_c_days";

    public static final String P_REPORT = "wm.w4.report", P_PRINT = "wm.w4.print", P_BINSTOCK_IMPORT = "wm.binstock.import";
    public static final String P_TR_PLAN = "wm.transferreq.plan", P_TR_CLOSE = "wm.transferreq.close", P_TR_CANCEL = "wm.transferreq.cancel", P_LD_START = "wm.loading.start", P_LD_CONFIRM = "wm.loading.confirm", P_LD_CANCEL = "wm.loading.cancel";

    public static final List<String> BIN_FIELDS = List.of("warehouse", "sectionCode", "binType", "aisle", "level", "position", "putawayBlock", "removalBlock", "maxWeightGrams", "maxVolumeMl");

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_REPORT, "Run the reconciliation of bin stock with book stock, the warehouse monitor, the count lists by ABC class and the warehouse KPIs"),
                new PermissionDef(P_PRINT, "Print pick lists, putaway lists, transfer orders, count sheets and bin labels"),
                new PermissionDef(P_BINSTOCK_IMPORT, "Load opening stock into storage bins from a file (no book stock is posted; reconcile afterwards)"));
    }

    /** WM-R01, R02, R03, R05, R31: bin master data. */
    public static DocType bin(DocType t) {
        return t.withField(Field.ref("warehouse", "Warehouse number (the plant and storage location must belong to it)", false, WAREHOUSE)).withField(Field.ref("sectionCode", "Storage section", false, SECTION)).withField(Field.ref("binType", "Bin type", false, BIN_TYPE))
                .withField(new Field("aisle", "Aisle", Type.TEXT, false)).withField(new Field("level", "Level", Type.TEXT, false)).withField(new Field("position", "Position", Type.TEXT, false))
                .withField(new Field("putawayBlock", "Blocked for putaway (stock may still be removed)", Type.BOOL, false)).withField(new Field("removalBlock", "Blocked for removal (stock may still be put away)", Type.BOOL, false))
                .withField(new Field("maxWeightGrams", "Largest load in grams (blank = from the bin type; 0 = unlimited)", Type.NUMBER, false)).withField(new Field("maxVolumeMl", "Largest volume in millilitres (blank = from the bin type; 0 = unlimited)", Type.NUMBER, false))
                .withTransition(new Transition("freeze_count", "Freeze for counting (no stock moves in or out)", List.of("ACTIVE"), "ACTIVE", WmDocTypes.P_BLOCK, false, List.of(new Field("reason", "Reason or count session", Type.TEXT, false))))
                .withTransition(new Transition("release_count", "Release the count freeze", List.of("ACTIVE"), "ACTIVE", WmDocTypes.P_BLOCK));
    }

    /** WM-R18: confirm a pick that found less than planned. */
    public static DocType task(DocType t) {
        return t.withTransition(new Transition("confirm_short", "Confirm with a shortfall (moves what was found, records the difference)", List.of("OPEN"), "CONFIRMED", WmDocTypes.P_CONFIRM, false,
                List.of(new Field("actualQty", "Quantity found and moved", Type.QTY, true), new Field("reason", "Reason for the difference", Type.TEXT, true), new Field("toBin", "Destination bin (overrides the suggestion)", Type.TEXT, false))));
    }

    public static List<DocType> docTypes() {
        DocType tr = DocType.of(WmDocTypes.MODULE, TRANSFER_REQ, "Transfer requirement").prefix("TR").statuses("OPEN", "PLANNED", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).plant("plant").optionalLines()
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("qty", "Quantity", Type.QTY, true))
                .field(new Field("uom", "Unit", Type.UOM, false)).field(new Field("toBin", "Destination bin (code)", Type.TEXT, false)).field(new Field("source", "Source (the movement or plan that needs it)", Type.TEXT, false)).field(new Field("requiredBy", "Required by", Type.DATE, false)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("plan", "Plan (create the transfer tasks)", List.of("OPEN"), "PLANNED", P_TR_PLAN, false, List.of(new Field("toBin", "Destination bin (when the requirement names none)", Type.TEXT, false))))
                .transition(new Transition("close", "Close (every task is confirmed)", List.of("PLANNED"), "CLOSED", P_TR_CLOSE))
                .transition(new Transition("cancel", "Cancel (open tasks are cancelled)", List.of("OPEN", "PLANNED"), "CANCELLED", P_TR_CANCEL)).build();
        DocType ld = DocType.of(WmDocTypes.MODULE, LOADING, "Loading (outbound staging and door)").prefix("LD").statuses("PLANNED", "LOADING", "LOADED", "CANCELLED").initial("PLANNED").editable("PLANNED").company(null).currency(null).date(null).plant("plant").optionalLines()
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("reference", "Delivery or order that is loaded", Type.TEXT, true))
                .field(Field.ref("door", "Door", false, DOCK)).field(Field.ref("stagingArea", "Staging area", false, DOCK)).field(new Field("plannedAt", "Planned loading start (yyyy-mm-ddThh:mm)", Type.TEXT, false)).field(new Field("slotMinutes", "Minutes the door is needed (blank = 60)", Type.NUMBER, false))
                .field(new Field("carrier", "Carrier or vehicle", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("start", "Start loading", List.of("PLANNED"), "LOADING", P_LD_START))
                .transition(new Transition("confirm_loaded", "Confirm loaded (all picks of the delivery are confirmed)", List.of("LOADING"), "LOADED", P_LD_CONFIRM, false, List.of(new Field("note", "Note", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel", List.of("PLANNED", "LOADING"), "CANCELLED", P_LD_CANCEL)).build();
        return List.of(tr, ld);
    }

    /** The existing storage type reference kind with the fields wave W4 adds (indicator, hazard). */
    public static RefKind storageType(RefKind base) {
        List<Field> f = new ArrayList<>(base.fields());
        f.add(Field.enumOf("indicator", "Storage type indicator", false, "PALLET", "SMALL_PARTS", "BULK", "HAZARDOUS", "COLD"));
        f.add(new Field("hazardAllowed", "Hazardous material may be stored here", Type.BOOL, false));
        return new RefKind(base.module(), base.kind(), base.label(), f, base.permissionObject());
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(WmDocTypes.MODULE, WAREHOUSE, "Warehouse numbers (the plants and storage locations a warehouse manages)", List.of(new Field("name", "Name", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, true),
                        new Field("storageLocations", "Storage locations, comma separated", Type.TEXT, true)), "warehouse"),
                new RefKind(WmDocTypes.MODULE, SECTION, "Storage sections", List.of(new Field("name", "Name", Type.TEXT, true), new Field("storageType", "Storage type", Type.TEXT, false), Field.enumOf("abcZone", "ABC zone (fast movers A near the issue area)", false, "A", "B", "C"),
                        new Field("hazardAllowed", "Hazardous material may be stored here", Type.BOOL, false)), "storagesection"),
                new RefKind(WmDocTypes.MODULE, BIN_TYPE, "Bin types", List.of(new Field("name", "Name", Type.TEXT, true), new Field("maxWeightGrams", "Largest load in grams (0 = unlimited)", Type.NUMBER, false), new Field("maxVolumeMl", "Largest volume in millilitres (0 = unlimited)", Type.NUMBER, false)), "bintype"),
                new RefKind(WmDocTypes.MODULE, MAT_LOGISTICS, "Material logistics data (the code is the material number)", List.of(new Field("unitWeightGrams", "Weight of one base unit in grams", Type.NUMBER, false), new Field("unitVolumeMl", "Volume of one base unit in millilitres", Type.NUMBER, false),
                        new Field("hazard", "Hazardous material", Type.BOOL, false), Field.enumOf("abcClass", "ABC class", false, "A", "B", "C"), new Field("storageTypeSequence", "Storage types to search for putaway, in order, comma separated (blank = all)", Type.TEXT, false),
                        Field.enumOf("removalRule", "Stock removal rule (blank = the storage type's strategy)", false, "FIFO", "LIFO", "SMALLEST_FIRST")), "matlogistics"),
                new RefKind(WmDocTypes.MODULE, DOCK, "Doors and staging areas", List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("dockKind", "Kind", true, "DOOR", "STAGING"), new Field("plant", "Plant", Type.PLANT, false), new Field("storageLocation", "Storage location", Type.TEXT, false)), "dock"));
    }
}
