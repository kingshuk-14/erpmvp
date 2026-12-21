package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the award hand-off, purchasing price conditions, vendor purchasing data and scheduling-agreement releases (the release permission itself, mm.schedule.release, is declared once by the SCHEDULE document type and shared by the agreement release endpoint). */
@Component
public class MmAwardPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new MmAwardTypes(), new PermissionDef(MmAwardTypes.P_HANDOFF, "Hand an awarded sourcing event over to purchasing (price conditions and vendor purchasing data)"),
                new PermissionDef("mm.po.price_override", "Enter a manual purchase-order price that differs from the purchasing price condition (a reason is mandatory, A-342)"));
    }
}
