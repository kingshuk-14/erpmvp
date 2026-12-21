package com.alphaxine.alphavyne.qm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class QmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "qm.module.access", SUMMARY_READ = "qm.summary.read", SUPPLIER_READ = "qm.supplier.read", CERT_VERIFY = "qm.cert.verify";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new QmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Quality module"), new PermissionDef(SUMMARY_READ, "View quality figures (lots by status, rejection rate)"), new PermissionDef(QmDocTypes.P_FLOW, "Open lots from goods receipts and raise non-conformance reports from lots"),
                new PermissionDef(QmDocTypes.P_CERT_REVOKE, "Revoke an issued certificate"), new PermissionDef(QmDocTypes.P_AUDIT_EXPORT, "Export the audit trail with a compliance profile"),
                new PermissionDef(QmDocTypes.P_CAPA_READ, "View corrective and preventive actions that are due or overdue"), new PermissionDef(QmDocTypes.P_SPC_READ, "View statistical process control charts"), new PermissionDef(SUPPLIER_READ, "View supplier quality scorecards"), new PermissionDef(CERT_VERIFY, "Verify a certificate"), new PermissionDef(QmDocTypes.P_CAL_READ, "View the calibration schedule and the lots affected by an out-of-tolerance instrument"),
                new PermissionDef(QmDocTypes.P_WARRANTY_DECIDE, "Accept, reject or resolve warranty claims"), new PermissionDef(QmDocTypes.P_WARRANTY_ANALYSE, "View warranty analysis and defect clusters"), new PermissionDef(QmDocTypes.P_VISION_REVIEW, "Review a vision inspection result"),
                new PermissionDef(QmDocTypes.P_DASHBOARD_READ, "View the quality dashboard (rejection, PPM, non-conformance ageing, SPC)"), new PermissionDef(QmDocTypes.P_WORKLIST_READ, "View the quality worklist (lots to inspect or decide, actions and instruments due)"),
                new PermissionDef(QmDocTypes.P_DEFECT_CANCEL, "Cancel a recorded defect"), new PermissionDef(QmDocTypes.P_NCRITEM_WORK, "Complete or cancel a notification item"),
                new PermissionDef(QmDocTypes.P_ANALYSIS_READ, "View defect Pareto, characteristic history and capability, batch status and where-used"), new PermissionDef(QmDocTypes.P_AUTO_DECIDE, "Run the automatic usage decision on a lot"));
    }
}
