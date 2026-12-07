package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.List;
import org.springframework.stereotype.Component;

/** Cost centres only (the common cut-over list): the same rules as the organisation importer with the type fixed. */
@Component
public class CostCentreImporter extends AbstractOrgImporter {
    public CostCentreImporter(OrgService service) { super(service); }

    @Override public String code() { return "COST_CENTRE"; }

    @Override public String title() { return "Cost centres"; }

    @Override public String description() { return "Cost centres of a company code. The company code must already exist. Rolling a batch back switches the cost centres off."; }

    @Override public int order() { return 12; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("companyCode", "Company code", "The company code the cost centre belongs to", "C100"),
                ImportColumn.req("code", "Cost centre", "Capital letters and digits, 2-10 characters", "CCPROD"),
                ImportColumn.req("name", "Name", "Description", "Production (demo)"));
    }

    @Override public List<String> keyColumns() { return List.of("companyCode", "code"); }

    @Override
    OrgService.UnitRequest request(ImportRow r) { return new OrgService.UnitRequest("COST_CENTRE", r.get("code"), r.get("name"), r.opt("companyCode"), null, null, true); }
}
