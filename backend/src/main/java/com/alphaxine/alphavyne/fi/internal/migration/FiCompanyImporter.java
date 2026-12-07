package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.List;
import org.springframework.stereotype.Component;

/** Switches Finance on for company codes that exist in the organisation structure: group currency, fiscal-year start, chart assignment, first fiscal year. */
@Component
public class FiCompanyImporter implements ImportHandler {
    private final CompanyService companies;

    public FiCompanyImporter(CompanyService companies) { this.companies = companies; }

    @Override public String code() { return "FI_COMPANY"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "Finance setup of company codes"; }

    @Override public String description() {
        return "Switches Finance on for company codes that already exist in the organisation structure (ORG_UNIT). Creates the fiscal periods from the first fiscal year: create them back to the oldest open item you will import. Cannot be rolled back (a ledger exists from then on).";
    }

    @Override public int order() { return 15; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("companyCode", "Company code", "An existing company code of the organisation structure", "C100"),
                ImportColumn.opt("groupCurrency", "Group currency", "ISO code; empty = the company's local currency", ""),
                ImportColumn.opt("fyStartMonth", "Fiscal year start month", "1-12; empty = the Finance default (April)", "4"),
                ImportColumn.opt("firstFiscalYear", "First fiscal year", "The calendar year in which the first fiscal year starts, e.g. 2025 for April 2025 to March 2026", "2025"),
                ImportColumn.opt("copyChartFrom", "Copy chart from", "Another company code already set up in Finance; empty = the whole chart", ""),
                ImportColumn.opt("retainedEarningsAccount", "Retained earnings account", "A postable equity account; empty = 320200", ""));
    }

    @Override public List<String> keyColumns() { return List.of("companyCode"); }

    @Override public String permission() { return FiPermissions.COMPANY_IMPORT; }

    private static CompanyService.EnableRequest request(ImportRow r) {
        return new CompanyService.EnableRequest(r.get("companyCode"), r.opt("groupCurrency"), r.opt("fyStartMonth") == null ? null : (int) ImportParse.whole(r.get("fyStartMonth"), 1, 12),
                r.opt("firstFiscalYear") == null ? null : (int) ImportParse.whole(r.get("firstFiscalYear"), 1990, 2200), r.opt("copyChartFrom"), r.opt("retainedEarningsAccount"));
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try { companies.validate(request(r)).forEach(r::error); }
            catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) r.ref(companies.enable(request(r), cx.user().username()).code());
    }
}
