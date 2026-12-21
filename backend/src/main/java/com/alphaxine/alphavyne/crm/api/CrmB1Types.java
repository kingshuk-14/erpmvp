package com.alphaxine.alphavyne.crm.api;

import static com.alphaxine.alphavyne.crm.api.CrmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/** Wave B1 CRM definitions: sales processes, lead assignment rules, service-line fields of an opportunity, permissions of the new reads. They ship empty. */
public final class CrmB1Types {
    private CrmB1Types() {}

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, CrmB1.SALES_PROCESS, "Sales processes (pipelines) by type of opportunity (CRM-016). An opportunity follows one process; a stage that names a process can only be used by it. Used only when crm.pipeline.processes_enabled is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("oppType", "Used by default for this type of opportunity (blank = chosen on the opportunity)", false, CrmB1.OPP_TYPES)), "salesprocess"),
                new RefKind(MODULE, CrmB1.LEAD_ASSIGN_RULE, "Lead assignment rules (CRM-013): the first rule by sequence whose source matches gives the lead to the owner with the fewest open leads that is under the capacity. Used only when crm.lead.assignment_enabled is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("sequence", "Sequence (lowest first)", Type.NUMBER, true), new Field("source", "Applies to lead source (blank = every source)", Type.TEXT, false),
                                new Field("owners", "Owners (user names, comma separated)", Type.TEXT, true), new Field("capacity", "Most open leads per owner (0 or blank = no limit)", Type.NUMBER, false)), "leadassignrule"));
    }

    /** Extra fields of an opportunity header. */
    public static List<Field> opportunityFields() {
        return List.of(Field.ref("salesProcess", "Sales process (blank = the default of the opportunity type)", false, CrmB1.SALES_PROCESS), Field.enumOf("oppType", "Type of opportunity", false, CrmB1.OPP_TYPES));
    }

    /** Extra fields of an opportunity line (services: one-time or recurring, discount, term). */
    public static List<Field> opportunityLineFields() {
        return List.of(Field.enumOf("lineKind", "ONE_TIME or RECURRING (the price of a recurring line is per month)", false, CrmB1.LINE_KINDS), new Field("discountBp", "Discount in basis points (1000 = 10 %)", Type.NUMBER, false),
                new Field("periodMonths", "Term in months of a recurring line (blank = 12)", Type.NUMBER, false), new Field("rateCard", "Rate card or price list entry this price comes from (reference text)", Type.TEXT, false));
    }

    public static List<Field> stageFields() {
        return List.of(Field.ref("process", "Sales process this stage belongs to (blank = every process)", false, CrmB1.SALES_PROCESS), new Field("requiredFields", "Opportunity fields that must be filled while at this stage, comma separated (use lines for the product lines)", Type.TEXT, false));
    }

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(CrmB1.P_ANALYTICS_READ, "View sales and service analytics: funnel, conversion, win rate, sales cycle, activity KPIs"),
                new PermissionDef(CrmB1.P_DUPLICATES_READ, "Find possible duplicate leads and contacts"),
                new PermissionDef(CrmB1.P_TASKS_READ, "View due and overdue sales tasks per owner"),
                new PermissionDef(CrmB1.P_QUOTE_PRINT, "Print the quotation PDF of an opportunity"));
    }
}
