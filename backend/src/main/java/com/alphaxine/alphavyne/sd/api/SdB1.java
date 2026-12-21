package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B1 Sales (SD-040 margin approval, SD-044 / FI-086 credit risk classes and review, SD-080 sales reports, order change adding lines, importers of open quotations and orders): names, switches and
 * permissions. Every switch defaults to OFF; with all of them off sales documents, credit checks and approvals are exactly those of wave A1.
 */
public final class SdB1 {
    private SdB1() {}

    public static final String CREDIT_RISK_CLASS = "CREDIT_RISK_CLASS";

    public static final String CFG_AMEND_ADD_LINES = "sd.order.amend_add_lines", CFG_MARGIN_APPROVAL = "sd.margin.approval_enabled", CFG_MARGIN_MIN_BP = "sd.margin.min_bp", CFG_MARGIN_UNKNOWN_OK = "sd.margin.unknown_cost_ok",
            CFG_CREDIT_RULES = "sd.credit.risk_rules_enabled";

    public static final String P_CREDIT_REVIEW_READ = "sd.creditreview.read", P_SALES_REPORT_READ = "sd.salesreport.read", P_IMPORT_ORDER = "sd.order.import", P_IMPORT_QUOTATION = "sd.quotation.import";

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(SdDocTypes.MODULE, CREDIT_RISK_CLASS, "Credit risk classes (SD-044): a cap on the credit limit, how often the customer's credit must be reviewed and how old the oldest open invoice may be. Used only when sd.credit.risk_rules_enabled is on; none ship",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("maxLimit", "Largest credit limit a customer of this class may have (company currency, minor units; blank or 0 = no cap)", Type.MONEY, false),
                        new Field("reviewMonths", "Credit review at least every this many months (blank or 0 = none)", Type.NUMBER, false), new Field("maxOverdueDays", "Orders are held while the oldest open invoice is more than this many days past its due date (blank or 0 = no rule)", Type.NUMBER, false)), "creditriskclass"));
    }

    /** Extra fields of a customer credit profile. */
    public static List<Field> profileFields() {
        return List.of(Field.ref("riskClass", "Credit risk class", false, CREDIT_RISK_CLASS), new Field("reviewedOn", "Credit last reviewed on", Type.DATE, false));
    }

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_CREDIT_REVIEW_READ, "View the customer credit reviews that are due"), new PermissionDef(P_SALES_REPORT_READ, "View sales reports: order backlog, billing list, sales by customer, material and month"),
                new PermissionDef(P_IMPORT_ORDER, "Import open sales orders (data migration)"), new PermissionDef(P_IMPORT_QUOTATION, "Import open quotations (data migration)"));
    }
}
