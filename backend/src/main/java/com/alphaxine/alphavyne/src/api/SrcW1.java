package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Wave W1 Sourcing: the sourcing task plan (SRC-002), alternates and attributes on event lines (SRC-003), the technical-only view of bids (SRC-007), the award optimiser (SRC-011), supplier surveys (SRC-025), rate-card
 * consumption (SRC-037) and spend by cost object (SRC-040). No new switch is needed: the new document kinds are inert until created and the reports only read.
 */
@Component
public final class SrcW1 implements PermissionProvider {
    public static final String TASK = "SRC_TASK", SURVEY = "SUPSURVEY";
    public static final String P_TECH_VIEW = "src.rfq.technical_view", P_OPTIMISE = "src.award.optimise", P_CONSUMPTION = "src.contractconsumption.read", P_COST_OBJECT_SPEND = "src.costobjectspend.read", P_SURVEY_SCORES = "src.surveyscores.read";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_TECH_VIEW, "View the bids of a two-envelope event without prices after the technical opening, to score them"), new PermissionDef(P_OPTIMISE, "Run the award optimiser on a closed event (a proposal only)"),
                new PermissionDef(P_CONSUMPTION, "View the consumption of a contract's rate card (ordered and delivered hours by role)"), new PermissionDef(P_COST_OBJECT_SPEND, "View purchase order spend by cost centre, project, order or internal order"),
                new PermissionDef(P_SURVEY_SCORES, "View the supplier survey scores"));
    }

    private static DocType.Builder base(String kind, String label, String prefix) { return DocType.of(SrcDocTypes.MODULE, kind, label).prefix(prefix).company(null).currency(null).date(null); }

    /** Extra line fields of a sourcing event line: alternates and attributes. */
    public static List<Field> rfqLineFields() {
        return List.of(new Field("alternateOf", "This line is an alternative to the event line with this number (SRC-003)", Type.NUMBER, false), new Field("attributes", "Required attributes of the line, as text (for example 'SLA 99.5 %; on-site')", Type.TEXT, false));
    }

    public static List<DocType> docTypes() {
        DocType task = base(TASK, "Sourcing task", "ST").statuses("OPEN", "DONE", "CANCELLED").initial("OPEN").editable("OPEN").optionalLines()
                .field(Field.doc("rfq", "Sourcing event", true, SrcDocTypes.RFQ)).field(new Field("title", "Task", Type.TEXT, true)).field(new Field("owner", "Owner (user name)", Type.TEXT, false)).field(new Field("dueDate", "Due date", Type.DATE, false))
                .field(new Field("description", "Description", Type.TEXTAREA, false)).field(SrcW3.taskDependsOn())
                .transition(new Transition("done", "Mark done", List.of("OPEN"), "DONE", "src.srctask.close")).transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", "src.srctask.close")).build();
        DocType survey = base(SURVEY, "Supplier survey", "SS").statuses("DRAFT", "SUBMITTED", "CANCELLED").initial("DRAFT").editable("DRAFT").partner("vendor", "VENDOR")
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("period", "Period (for example 2026-H2)", Type.TEXT, true)).field(new Field("surveyDate", "Survey date", Type.DATE, true)).field(new Field("respondent", "Respondent (who answered)", Type.TEXT, false))
                .line(new Field("criterion", "Criterion (for example quality, delivery, communication)", Type.TEXT, true)).line(new Field("score", "Score 0-100", Type.NUMBER, true)).line(new Field("comment", "Comment", Type.TEXT, false))
                .transition(new Transition("submit", "Submit", List.of("DRAFT"), "SUBMITTED", "src.supsurvey.submit")).transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", "src.supsurvey.submit")).build();
        return List.of(task, survey);
    }
}
