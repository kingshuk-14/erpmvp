package com.alphaxine.alphavyne.pp.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PpPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "pp.module.access", SUMMARY_READ = "pp.summary.read", SCHEDULE_RUN = "pp.schedule.run", CAPACITY_READ = "pp.capacity.read", PRODORDER_READ = "pp.prodorder.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new PpDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Production module"), new PermissionDef(SUMMARY_READ, "View production order figures"), new PermissionDef(SCHEDULE_RUN, "Schedule production orders against work-centre capacity"), new PermissionDef(CAPACITY_READ, "View work-centre capacity and load"), new PermissionDef(PpDocTypes.P_PRD_DEFECT, "Report a defect on a production order (rework or scrap)"), new PermissionDef(PpDocTypes.P_MRP_RUN, "Run material requirements planning and turn its proposals into requisitions"),
                new PermissionDef(PpDocTypes.P_STOCKREQ_READ, "View the stock and requirements list of a product"), new PermissionDef(PpDocTypes.P_REPORT_READ, "View production management reports (schedule adherence)"));
    }
}
