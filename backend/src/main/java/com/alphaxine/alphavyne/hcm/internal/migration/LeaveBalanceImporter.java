package com.alphaxine.alphavyne.hcm.internal.migration;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HcmMigrationPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Opening leave balances and leave taken before go-live (HCM-035, PLATFORM-075) as LEAVE_ADJUSTMENT documents, created and applied through the document engine so the rules of the screens
 * hold (active employee and leave type, half-day steps, once per opening balance, never one's own balance). Rolling back reverses the adjustments; nothing is deleted.
 */
@Component
public class LeaveBalanceImporter implements ImportHandler {
    private final DocEngine engine;

    public LeaveBalanceImporter(DocEngine engine) { this.engine = engine; }

    @Override public String code() { return "LEAVE_BALANCE"; }
    @Override public String module() { return "hcm"; }
    @Override public String title() { return "Opening leave balances"; }
    @Override public String description() {
        return "One row per employee, leave type and year: the balance brought in (OPENING_BALANCE) or the leave already taken before go-live (TAKEN_BEFORE), in half-day steps. Load the employees first. The balances are as of the cut-over date: the figures are yours, none is computed here. Rolling back reverses the adjustments.";
    }
    @Override public int order() { return 95; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("employee", "Employee", "Employee number or the legacy id of an imported employee", "E-0001"), ImportColumn.req("leaveType", "Leave type", "Code of an existing leave type", "ANNUAL"),
                ImportColumn.req("year", "Year", "Calendar year the figure counts in", "2026"), ImportColumn.req("adjustmentType", "Type", "OPENING_BALANCE (adds) or TAKEN_BEFORE (subtracts)", "OPENING_BALANCE"),
                ImportColumn.req("days", "Days", "Positive, in half-day steps (0.5, 1, 12.5)", "12.5"), ImportColumn.opt("reason", "Source", "Where the figure comes from (default: data migration)", "Closing leave register 2026-11-30"));
    }
    @Override public List<String> keyColumns() { return List.of("employee", "leaveType", "year", "adjustmentType"); }
    @Override public String permission() { return HcmMigrationPermissions.LEAVE_BALANCE_IMPORT; }
    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private Map<String, Object> header(ImportContext cx, ImportRow r) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("employee", cx.resolve("EMPLOYEE", r.get("employee")).orElse(r.get("employee")));
        h.put("leaveType", r.get("leaveType"));
        h.put("year", ImportParse.whole(r.get("year"), 2000, 2100));
        String t = r.get("adjustmentType").toUpperCase(java.util.Locale.ROOT);
        if (!List.of("OPENING_BALANCE", "TAKEN_BEFORE").contains(t)) throw new IllegalArgumentException("Type must be OPENING_BALANCE or TAKEN_BEFORE.");
        h.put("adjustmentType", t);
        h.put("days", new java.math.BigDecimal(ImportParse.qtyMilli(r.get("days"))).movePointLeft(3));
        h.put("reason", r.opt("reason") == null ? "Data migration (batch)" : r.get("reason"));
        return h;
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ImportRow r : rows) {
            try {
                if (!seen.add(String.join("|", r.get("employee"), r.get("leaveType"), r.get("year"), r.get("adjustmentType").toUpperCase(java.util.Locale.ROOT)))) r.error("The same employee, leave type, year and type appears twice in the file.");
                Map<String, Object> h = header(cx, r);
                java.math.BigDecimal days = (java.math.BigDecimal) h.get("days");
                if (days.signum() <= 0 || days.multiply(java.math.BigDecimal.valueOf(2)).stripTrailingZeros().scale() > 0) r.error("Days must be positive and in half-day steps (0.5, 1, 12.5).");   // the screen's rule, which engine.check does not run
                engine.check("hcm", HcmDocTypes.LEAVE_ADJUSTMENT, h, List.of(), cx.user()).forEach(r::error);
            } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            Doc d = engine.create("hcm", HcmDocTypes.LEAVE_ADJUSTMENT, header(cx, r), List.of(), cx.user());
            engine.transition("hcm", HcmDocTypes.LEAVE_ADJUSTMENT, d.number(), "apply", Map.of(), cx.user());
            r.ref(d.number());
        }
    }

    @Override public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow r : rows) if (r.ref() != null) engine.transition("hcm", HcmDocTypes.LEAVE_ADJUSTMENT, r.ref(), "reverse", Map.of("reason", "Rolled back with data migration batch " + cx.batchId()), cx.user());
    }
}
