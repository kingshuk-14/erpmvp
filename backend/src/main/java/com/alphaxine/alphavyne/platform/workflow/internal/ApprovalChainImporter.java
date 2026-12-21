package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** PLATFORM-075: CSV import of approval chains. Steps are written level:permission separated by semicolons, e.g. 1:workflow.approval.level1;2:workflow.approval.level2. */
@Component
public class ApprovalChainImporter implements ImportHandler {
    private final WorkflowService workflow;

    public ApprovalChainImporter(WorkflowService workflow) { this.workflow = workflow; }

    @Override public String code() { return "APPROVAL_CHAIN"; }
    @Override public String module() { return "workflow"; }
    @Override public String title() { return "Approval chains"; }
    @Override public String description() { return "One row per chain: document type (module.KIND), company code (blank = all), currency, amount band in minor units and the steps as level:permission[:group[:ANY|ALL]];... (a group and mode make steps parallel; they take effect only while workflow.parallel_levels.enabled is on)."; }
    @Override public int order() { return 6; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("docType", "Document type", "module.KIND", "mm.PURCHASE_ORDER"), ImportColumn.opt("company", "Company code", "blank = all", "1000"), ImportColumn.opt("currency", "Currency", "", "INR"),
                ImportColumn.opt("minAmount", "From amount", "minor units", "0"), ImportColumn.opt("maxAmount", "Up to amount", "minor units", "10000000"), ImportColumn.req("steps", "Steps", "level:permission[:group[:mode]];...", "1:workflow.approval.level1"),
                ImportColumn.opt("description", "Description", "", "Orders up to 1 lakh"));
    }
    @Override public List<String> keyColumns() { return List.of("docType", "company", "minAmount", "maxAmount"); }
    @Override public String permission() { return WorkflowPermissions.CHAIN_UPDATE; }

    private WorkflowService.ChainIn chain(ImportRow r) {
        List<WorkflowService.StepIn> steps = new ArrayList<>();
        for (String s : r.get("steps").split(";")) {
            if (s.isBlank()) continue;
            String[] p = s.trim().split(":", 4);   // level:permission[:group[:mode]]; group and mode make steps parallel (workflow.parallel_levels.enabled)
            if (p.length < 2) { r.error("Step '" + s + "' must be level:permission[:group[:ANY|ALL]]."); continue; }
            String group = p.length > 2 && !p[2].isBlank() ? p[2].trim() : null, mode = p.length > 3 && !p[3].isBlank() ? p[3].trim().toUpperCase(java.util.Locale.ROOT) : null;
            if (mode != null && !mode.equals("ANY") && !mode.equals("ALL")) { r.error("Step mode must be ANY or ALL: " + s); continue; }
            if (mode != null && group == null) { r.error("A step mode needs a group: " + s); continue; }
            try { steps.add(new WorkflowService.StepIn(Integer.parseInt(p[0].trim()), p[1].trim(), null, null, group, mode)); } catch (NumberFormatException e) { r.error("Step level must be a number: " + s); }
        }
        Long min = null, max = null;
        try { if (r.opt("minAmount") != null) min = Long.parseLong(r.get("minAmount")); if (r.opt("maxAmount") != null) max = Long.parseLong(r.get("maxAmount")); } catch (NumberFormatException e) { r.error("Amounts must be whole numbers (minor units)."); }
        return new WorkflowService.ChainIn(r.opt("docType"), r.opt("company"), r.opt("currency"), min, max, steps, r.opt("description"), true);
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) { if (r.ok()) { WorkflowService.ChainIn c = chain(r); if (r.ok() && c.steps().isEmpty()) r.error("At least one step is needed."); } }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try { Doc d = workflow.createChain(chain(r), cx.user().username()); r.ref(d.number()); }
            catch (PlatformException e) { throw new IllegalStateException("Row " + r.number() + ": " + e.getMessage(), e); }
        }
    }
}
