package com.alphaxine.alphavyne.wm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Warehouse management: storage bins, transfer tasks (putaway, pick, transfer) and the storage types that carry the strategies (WM-001). */
@Component
public class WmDocTypes implements DocTypeProvider {
    public static final String MODULE = "wm";
    public static final String BIN = "BIN", TASK = "TASK", STORAGE_TYPE = "STORAGE_TYPE", SCANSESSION = "SCANSESSION", WAVE = "WAVE", XDOCK = "XDOCK", BARCODE_MAP = "BARCODE_MAP";
    public static final String[] ROLES = {"RECEIVING", "STORAGE", "ISSUING"};
    public static final String[] PUTAWAY = {"FIXED_BIN", "ADD_TO_EXISTING", "NEXT_EMPTY_BIN", "NEAREST_BIN", "BEST_FIT"};
    public static final String[] PICKING = {"FIFO", "LARGEST_FIRST", "PICK_PATH"};
    public static final String P_BLOCK = "wm.bin.block", P_CONFIRM = "wm.task.confirm", P_CANCEL = "wm.task.cancel",
            P_SCAN_CLOSE = "wm.scansession.close", P_SCAN_CANCEL = "wm.scansession.cancel", P_WAVE_RELEASE = "wm.wave.release", P_WAVE_COMPLETE = "wm.wave.complete", P_WAVE_CANCEL = "wm.wave.cancel",
            P_XDOCK_ALLOCATE = "wm.xdock.allocate", P_XDOCK_DISPATCH = "wm.xdock.dispatch", P_XDOCK_CANCEL = "wm.xdock.cancel";
    public static final String[] PROCESSES = {"INBOUND", "OUTBOUND", "COUNT"};

    @Override
    public List<DocType> docTypes() {
        DocType bin = DocType.of(MODULE, BIN, "Storage bin").prefix("BIN").statuses("ACTIVE", "BLOCKED").initial("ACTIVE").editable("ACTIVE").company(null).currency(null).date(null).plant("plant")
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("binCode", "Bin code", Type.TEXT, true))
                .field(Field.ref("storageType", "Storage type", true, STORAGE_TYPE)).field(new Field("capacity", "Capacity in base units (blank = unlimited)", Type.QTY, false))
                .field(new Field("fixedMaterial", "Fixed material (fixed-bin putaway)", Type.MATERIAL, false))
                .field(new Field("sequence", "Sequence (distance from receiving; lower is nearer: nearest-bin putaway and pick path)", Type.NUMBER, false))
                .field(new Field("zone", "Pick zone (zone picking: a wave route is split per zone, one picker per zone)", Type.TEXT, false))
                .transition(new Transition("block", "Block", List.of("ACTIVE"), "BLOCKED", P_BLOCK))
                .transition(new Transition("unblock", "Unblock", List.of("BLOCKED"), "ACTIVE", P_BLOCK)).build();
        DocType task = DocType.of(MODULE, TASK, "Transfer task").prefix("TT").statuses("OPEN", "CONFIRMED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).plant("plant")
                .field(Field.enumOf("taskType", "Task type", true, "PUTAWAY", "PICK", "TRANSFER", "CROSSDOCK")).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("material", "Material", Type.MATERIAL, true))
                .field(new Field("qty", "Quantity", Type.QTY, true)).field(new Field("uom", "Unit", Type.UOM, true)).field(new Field("fromBin", "From bin (code)", Type.TEXT, true))
                .field(new Field("toBin", "To bin (code)", Type.TEXT, true)).field(new Field("reference", "Reference (goods receipt, delivery...)", Type.TEXT, false))
                .transition(new Transition("confirm", "Confirm", List.of("OPEN"), "CONFIRMED", P_CONFIRM, false, List.of(new Field("toBin", "Destination bin (overrides the suggestion)", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_CANCEL)).build();
        DocType session = DocType.of(MODULE, SCANSESSION, "Scan session (barcode / RFID)").prefix("SS").statuses("OPEN", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).plant("plant")
                .field(Field.enumOf("process", "Process", true, PROCESSES)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true))
                .field(new Field("reference", "Reference (goods receipt, delivery, count list)", Type.TEXT, false)).field(new Field("blind", "Blind count (counters never see the book quantity)", Type.BOOL, false))
                .transition(new Transition("close", "Close (count: compute variances)", List.of("OPEN"), "CLOSED", P_SCAN_CLOSE)).transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_SCAN_CANCEL)).build();
        DocType wave = DocType.of(MODULE, WAVE, "Pick wave").prefix("WV").statuses("OPEN", "RELEASED", "COMPLETED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).plant("plant")
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true))
                .field(Field.enumOf("mode", "Picking mode (BATCH picks one total per material, DISCRETE one pick per line)", true, "BATCH", "DISCRETE")).field(new Field("note", "Note", Type.TEXT, false)).field(new Field("byZone", "Zone picking (split the route per pick zone)", Type.BOOL, false))
                .line(new Field("reference", "Order or delivery", Type.TEXT, true)).line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true))
                .transition(new Transition("release", "Release (create pick tasks)", List.of("OPEN"), "RELEASED", P_WAVE_RELEASE)).transition(new Transition("complete", "Complete", List.of("RELEASED"), "COMPLETED", P_WAVE_COMPLETE))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN", "RELEASED"), "CANCELLED", P_WAVE_CANCEL)).build();
        DocType xdock = DocType.of(MODULE, XDOCK, "Cross-dock").prefix("XD").statuses("OPEN", "ALLOCATED", "DISPATCHED", "CANCELLED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).plant("plant")
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("material", "Material", Type.MATERIAL, true))
                .field(new Field("qty", "Quantity", Type.QTY, true)).field(new Field("inboundRef", "Inbound goods receipt(s) (reference of the putaway tasks; several receipts separated by commas are consolidated, oldest first)", Type.TEXT, true))
                .field(new Field("outboundRef", "Outbound delivery or order", Type.TEXT, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("allocate", "Allocate (replaces putaway by a dock-to-dock move)", List.of("OPEN"), "ALLOCATED", P_XDOCK_ALLOCATE)).transition(new Transition("dispatch", "Dispatch (after the task is confirmed)", List.of("ALLOCATED"), "DISPATCHED", P_XDOCK_DISPATCH))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN", "ALLOCATED"), "CANCELLED", P_XDOCK_CANCEL)).build();
        List<DocType> all = new java.util.ArrayList<>(List.of(WmW4.bin(bin), WmW4.task(task), session, wave, xdock));
        all.addAll(WmW4.docTypes());
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(baseRefKinds());
        all.addAll(WmW4.refKinds());
        return all;
    }

    private static List<RefKind> baseRefKinds() {
        List<RefKind> base = baseRefKinds0();
        return base.stream().map(r -> STORAGE_TYPE.equals(r.kind()) ? WmW4.storageType(r) : r).toList();
    }

    private static List<RefKind> baseRefKinds0() {
        return List.of(new RefKind(MODULE, BARCODE_MAP, "Barcode map (GTIN or internal label to material and units per scan)",
                        List.of(new Field("material", "Material number", Type.TEXT, true), new Field("unitQty", "Base units per scanned unit (default 1; a case of 12 is 12)", Type.QTY, false), new Field("description", "Description", Type.TEXT, false)), "barcodemap"),
                new RefKind(MODULE, STORAGE_TYPE, "Storage types (role and strategies)",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("role", "Role in the warehouse", true, ROLES),
                        Field.enumOf("putawayStrategy", "Putaway strategy (storage role)", false, PUTAWAY), Field.enumOf("pickStrategy", "Picking strategy (storage role)", false, PICKING)), "storagetype"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(STORAGE_TYPE, "REC", java.util.Map.of("name", "Goods receiving (demo)", "role", "RECEIVING")),
                new RefSeed(STORAGE_TYPE, "STO", java.util.Map.of("name", "Shelf storage (demo)", "role", "STORAGE", "putawayStrategy", "NEXT_EMPTY_BIN", "pickStrategy", "FIFO")),
                new RefSeed(STORAGE_TYPE, "ISS", java.util.Map.of("name", "Goods issue staging (demo)", "role", "ISSUING")));
    }
}
