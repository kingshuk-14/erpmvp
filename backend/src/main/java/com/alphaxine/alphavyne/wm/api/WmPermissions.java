package com.alphaxine.alphavyne.wm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class WmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "wm.module.access";
    public static final String BINSTOCK_READ = "wm.binstock.read";
    public static final String PICK_PLAN = "wm.pick.plan";
    public static final String KIT_READ = "wm.kit.read";
    public static final String SCAN_SUBMIT = "wm.scan.submit", VISIBILITY_READ = "wm.visibility.read", SLOTTING_READ = "wm.slotting.read", REPLEN_READ = "wm.replen.read", RFID_INGEST = "wm.rfid.ingest";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new WmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Warehouse module"), new PermissionDef(BINSTOCK_READ, "View stock per storage bin and putaway suggestions"),
                new PermissionDef(KIT_READ, "View and create production kits (staging a production order's components)"),
                new PermissionDef(PICK_PLAN, "Create pick tasks for a material and quantity"),
                new PermissionDef(SCAN_SUBMIT, "Resolve barcodes and submit scan events from a scanner or phone"), new PermissionDef(VISIBILITY_READ, "Real-time inventory visibility"),
                new PermissionDef(SLOTTING_READ, "Slotting recommendations"), new PermissionDef(REPLEN_READ, "Replenishment suggestions"), new PermissionDef(RFID_INGEST, "Submit RFID read batches"));
    }
}
