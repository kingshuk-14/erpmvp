package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingPermissions;
import java.util.List;
import org.springframework.stereotype.Component;

/** PLATFORM-075: CSV import of number ranges, including the start value for legacy numbers (PLATFORM-038). Adds ranges only; an existing range is rejected. */
@Component
public class NumberRangeImporter implements ImportHandler {
    private final NumberingService numbering;

    public NumberRangeImporter(NumberingService numbering) { this.numbering = numbering; }

    @Override public String code() { return "NUMBER_RANGE"; }
    @Override public String module() { return "numbering"; }
    @Override public String title() { return "Number ranges"; }
    @Override public String description() { return "One row per range: object key, company code or *, fiscal year (0 = none), prefix, width, next value and maximum. Adds ranges only."; }
    @Override public int order() { return 5; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("objectKey", "Object key", "2-40 characters A-Z, 0-9, _", "FI_JOURNAL"), ImportColumn.opt("scope", "Scope", "* or a company code", "*"),
                ImportColumn.opt("fiscalYear", "Fiscal year", "0 or 2000-2100", "0"), ImportColumn.opt("prefix", "Prefix", "up to 10 characters", "JV-"), ImportColumn.opt("padLength", "Width", "1-18", "7"),
                ImportColumn.opt("nextValue", "Next value", "at least 1", "1"), ImportColumn.opt("maxValue", "Maximum", "", "9999999"), ImportColumn.opt("description", "Description", "", "Journals"));
    }
    @Override public List<String> keyColumns() { return List.of("objectKey", "scope", "fiscalYear"); }
    @Override public String permission() { return NumberingPermissions.RANGE_CREATE; }

    private static Long lng(ImportRow r, String c) {
        String v = r.opt(c);
        if (v == null) return null;
        try { return Long.parseLong(v); } catch (NumberFormatException e) { r.error(c + " must be a whole number."); return null; }
    }

    private NumberingService.RangeRequest request(ImportRow r) {
        Long fy = lng(r, "fiscalYear"), pad = lng(r, "padLength"), next = lng(r, "nextValue"), max = lng(r, "maxValue");
        return new NumberingService.RangeRequest(r.opt("objectKey"), r.opt("scope"), fy == null ? null : fy.intValue(), r.opt("prefix"), pad == null ? null : pad.intValue(), next, max, true, r.opt("description"), null);
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            if (!r.ok()) continue;
            NumberingService.RangeRequest q = request(r);
            if (!r.ok()) continue;
            String scope = q.scope() == null ? "*" : q.scope();
            int fy = q.fiscalYear() == null ? 0 : q.fiscalYear();
            if (numbering.list().stream().anyMatch(x -> x.objectKey().equals(q.objectKey()) && x.scope().equals(scope) && x.fiscalYear() == fy)) r.error("A range for " + q.objectKey() + " / " + scope + " / " + fy + " already exists; change it in the Admin Console.");
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try { NumberRange n = numbering.create(request(r), cx.user().username()); r.ref(n.objectKey() + "/" + n.scope() + "/" + n.fiscalYear()); }
            catch (PlatformException e) { throw new IllegalStateException("Row " + r.number() + ": " + e.getMessage(), e); }
        }
    }
}
