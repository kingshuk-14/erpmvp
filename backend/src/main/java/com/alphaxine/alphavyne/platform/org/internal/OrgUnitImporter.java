package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.List;
import org.springframework.stereotype.Component;

/** Organisation structure: company codes, plants, storage locations, cost centres, profit centres. Parents must come before their children in the file. */
@Component
public class OrgUnitImporter extends AbstractOrgImporter {
    public OrgUnitImporter(OrgService service) { super(service); }

    @Override public String code() { return "ORG_UNIT"; }

    @Override public String title() { return "Organisation units"; }

    @Override public String description() {
        return "Company codes, plants, storage locations, cost centres and profit centres. List parents before their children (company code, then plants, then storage locations and centres). "
                + "Rolling a batch back switches the units off; their codes stay used.";
    }

    @Override public int order() { return 10; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("type", "Type", "COMPANY_CODE, PLANT, STORAGE_LOCATION, COST_CENTRE or PROFIT_CENTRE", "PLANT"),
                ImportColumn.req("code", "Code", "Capital letters and digits (2-6 characters; cost and profit centres 2-10)", "P100"),
                ImportColumn.req("name", "Name", "Description", "Demo Works (demo)"),
                ImportColumn.opt("parent", "Parent", "Company code for plants and centres; plant for storage locations; empty for a company code", "C100"),
                ImportColumn.opt("country", "Country", "Two-letter ISO code (company codes and plants)", "IN"),
                ImportColumn.opt("currency", "Currency", "Local currency of a company code (ISO, must exist in master data)", "INR"));
    }

    @Override public List<String> keyColumns() { return List.of("type", "parent", "code"); }

    @Override
    OrgService.UnitRequest request(ImportRow r) {
        return new OrgService.UnitRequest(r.get("type").toUpperCase(java.util.Locale.ROOT), r.get("code"), r.get("name"), r.opt("parent"), r.opt("country"), r.opt("currency"), true);
    }
}
