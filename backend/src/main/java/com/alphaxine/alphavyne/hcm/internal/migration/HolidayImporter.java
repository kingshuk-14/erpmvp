package com.alphaxine.alphavyne.hcm.internal.migration;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HcmMigrationPermissions;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.hcm.internal.service.HcmCore;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Holidays from a list the OWNER supplies (HCM-038, PLATFORM-094): no date is built in. One row per date; a restricted (optional) holiday stays a working day for leave counting.
 * The code of the record is H-YYYYMMDD, so loading the same date twice is refused. Rolling back switches the holidays off (they are never deleted).
 */
@Component
public class HolidayImporter implements ImportHandler {
    private final HcmCore core;
    private final AuditLog audit;

    public HolidayImporter(HcmCore core, AuditLog audit) { this.core = core; this.audit = audit; }

    @Override public String code() { return "HOLIDAY"; }
    @Override public String module() { return "hcm"; }
    @Override public String title() { return "Holidays"; }
    @Override public String description() { return "One row per holiday date from the official list your HR supplies (nothing is built in). Optional = restricted holiday: shown, but still a working day for leave counting. One company-wide calendar (decision A-742). Rolling back switches the holidays off."; }
    @Override public int order() { return 85; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("date", "Date", "YYYY-MM-DD", "2026-01-26"), ImportColumn.req("name", "Name", "Name of the holiday (fictional in demo files)", "Republic Day (example)"),
                ImportColumn.opt("optional", "Optional", "yes for a restricted holiday", "no"));
    }
    @Override public List<String> keyColumns() { return List.of("date"); }
    @Override public String permission() { return HcmMigrationPermissions.HOLIDAY_IMPORT; }
    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    static String codeOf(java.time.LocalDate d) { return "H-" + d.toString().replace("-", ""); }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ImportRow r : rows) {
            try {
                java.time.LocalDate d = ImportParse.date(r.get("date"));
                if (!seen.add(d.toString())) r.error("The date " + d + " appears twice in the file.");
                if (core.ref(HcmDocTypes.HOLIDAY, codeOf(d)).isPresent()) r.error("The date " + d + " is already a holiday.");
                if (r.get("name").length() > 120) r.error("The name is longer than 120 characters.");
            } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            java.time.LocalDate d = ImportParse.date(r.get("date"));
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", r.get("name")); f.put("date", d.toString());
            if (List.of("yes", "true", "y", "1").contains(r.get("optional").toLowerCase(java.util.Locale.ROOT))) f.put("optional", true);
            var at = core.now();
            core.store().insert(new Doc(0, "ref." + HcmDocTypes.HOLIDAY, codeOf(d), null, "ACTIVE", null, null, null, 0, f, cx.user().username(), at, cx.user().username(), at, 0));
            audit.record(AuditEvent.of(cx.user().username(), "hcm", "REFERENCE_CREATED", "ref." + HcmDocTypes.HOLIDAY, codeOf(d)).withAfter(f).withDetail("data migration batch " + cx.batchId()));
            r.ref(codeOf(d));
        }
    }

    @Override public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow r : rows) if (r.ref() != null) core.store().findForUpdate("ref." + HcmDocTypes.HOLIDAY, r.ref()).ifPresent(h -> {
            core.store().update(new Doc(h.id(), h.kind(), h.number(), null, "INACTIVE", null, null, null, 0, h.data(), h.createdBy(), h.createdAt(), cx.user().username(), core.now(), h.version()));
            audit.record(AuditEvent.of(cx.user().username(), "hcm", "REFERENCE_UPDATED", h.kind(), h.number()).withDetail("switched off: rollback of data migration batch " + cx.batchId()));
        });
    }
}
