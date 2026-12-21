package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B2 Project System: PS-056 formatted project status report (screen and PDF), PS-011 project in project (programme) hierarchy, PS-010 planning and simulation versions of a project. Every behaviour change
 * is behind a configuration key that defaults to off; with all of them off a project, its reports and its postings are exactly as before.
 */
public final class PsB2 {
    private PsB2() {}

    public static final String VERSION = "PSVERSION";
    public static final String[] VERSION_KINDS = {"SIMULATION", "PLANNING"};

    public static final String CFG_HIERARCHY = "ps.hierarchy.enabled", CFG_HIERARCHY_DEPTH = "ps.hierarchy.max_depth", CFG_VERSIONS = "ps.versions.enabled";

    public static final String P_STATUS_READ = "ps.statusreport.read", P_STATUS_PRINT = "ps.statusreport.print", P_PROGRAMME_READ = "ps.programme.read", P_VERSION_COMPARE = "ps.psversion.compare";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_STATUS_READ, "View the project status report: progress, budget, forecast, dates, billing and open milestones in one page"),
                new PermissionDef(P_STATUS_PRINT, "Print the project status report as PDF"),
                new PermissionDef(P_PROGRAMME_READ, "View the roll-up of a programme (a project with sub-projects)"),
                new PermissionDef(P_VERSION_COMPARE, "Compare a planning or simulation version of a project with the live project"));
    }

    /** PS-011: the parent project of a sub-project. */
    public static List<Field> projectFields() {
        return List.of(Field.doc("parentProject", "Parent project (programme); needs ps.hierarchy.enabled", false, PsDocTypes.PROJECT));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("ps", VERSION, "Project version (planning or simulation)").prefix("PV").statuses("DRAFT", "FROZEN").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(Field.enumOf("versionKind", "SIMULATION (what-if, never applied) or PLANNING (a proposed plan to compare)", true, VERSION_KINDS))
                .field(new Field("label", "Label", Type.TEXT, true)).field(new Field("note", "Assumptions", Type.TEXT, false))
                .line(new Field("wbs", "WBS element", Type.TEXT, true)).line(new Field("name", "Name", Type.TEXT, false)).line(new Field("parent", "Parent WBS element", Type.TEXT, false))
                .line(new Field("budget", "Budget (leaf elements)", Type.MONEY, false)).line(new Field("start", "Planned start", Type.DATE, false)).line(new Field("finish", "Planned finish", Type.DATE, false)).optionalLines()
                .transition(new Transition("freeze", "Freeze the version (read only)", List.of("DRAFT"), "FROZEN", "ps.psversion.freeze")).build());
    }
}
