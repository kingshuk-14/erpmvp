package com.alphaxine.alphavyne.hcm.internal.migration;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HcmMigrationPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Employee master records through the document engine (numbering, org scope, field rules, HCM hooks). The manager is an employee number or the legacy id of an employee
 * imported earlier (in an earlier batch, or higher up in the same file: list managers before the people who report to them). Only fictional data belongs in demo files;
 * real personal data must follow your data-protection rules (see the data-migration guide).
 */
@Component
public class EmployeeImporter implements ImportHandler {
    private final DocEngine engine;

    private final OrgDirectory org;

    public EmployeeImporter(DocEngine engine, OrgDirectory org) {
        this.engine = engine;
        this.org = org;
    }

    @Override public String code() { return "EMPLOYEE"; }

    @Override public String module() { return "hcm"; }

    @Override public String title() { return "Employees"; }

    @Override public String description() {
        return "One row per employee. Company code and cost centre must exist in the organisation structure. The manager is an employee number or an earlier legacy id; list managers first. "
                + "Payroll, leave balances and bank data are not imported here. An employee cannot be deleted, so this importer cannot be rolled back: end employment with the Terminate action.";
    }

    @Override public int order() { return 90; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("legacyId", "Legacy id", "Employee number in the old system (unique, stable)", "E-0001"),
                ImportColumn.req("name", "Name", "Full name (fictional in demo data)", "Asha Rao (demo)"),
                ImportColumn.req("companyCode", "Company code", "An existing company code", "C100"),
                ImportColumn.req("costCentre", "Cost centre", "An existing cost centre code", "CCPROD"),
                ImportColumn.req("position", "Position", "Job title", "Machine operator"),
                ImportColumn.req("employmentType", "Employment type", "PERMANENT, CONTRACT or CONTINGENT", "PERMANENT"),
                ImportColumn.req("joiningDate", "Joining date", "YYYY-MM-DD", "2024-06-03"),
                ImportColumn.opt("department", "Department", "", "Production"),
                ImportColumn.opt("manager", "Reports to", "Employee number or legacy id of the manager", ""),
                ImportColumn.opt("email", "Work email", "", "asha.rao@demo.example"),
                ImportColumn.opt("workCountry", "Country of work", "Two-letter ISO code", "IN"),
                ImportColumn.opt("contractEnd", "Contract end", "Required for CONTRACT and CONTINGENT, YYYY-MM-DD", ""),
                ImportColumn.opt("grade", "Grade", "The key of the cost rate that values this person's hours (see Cost rates); needed before timesheets can be approved while the margin basis is HOURS", "G2"));
    }

    @Override public List<String> keyColumns() { return List.of("legacyId"); }

    @Override public String permission() { return HcmMigrationPermissions.EMPLOYEE_IMPORT; }

    private Map<String, Object> header(ImportRow r, String manager) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("name", r.get("name"));
        h.put("companyCode", r.get("companyCode"));
        h.put("costCentre", r.get("costCentre"));
        h.put("position", r.get("position"));
        h.put("employmentType", r.get("employmentType").toUpperCase(java.util.Locale.ROOT));
        h.put("joiningDate", ImportParse.date(r.get("joiningDate")).toString());
        for (String c : List.of("department", "email", "workCountry", "grade")) if (r.opt(c) != null) h.put(c, r.get(c));
        if (r.opt("contractEnd") != null) h.put("contractEnd", ImportParse.date(r.get("contractEnd")).toString());
        if (manager != null) h.put("manager", manager);
        return h;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            try {
                String m = r.opt("manager");
                boolean planned = m != null && inFile.contains(m.toLowerCase(java.util.Locale.ROOT));
                String resolved = m == null || planned ? null : cx.resolve("EMPLOYEE", m).orElse(m);
                if (!org.costCentreExists(r.get("costCentre"))) r.error("Cost centre " + r.get("costCentre") + " does not exist in the organisation structure.");
                engine.check("hcm", HcmDocTypes.EMPLOYEE, header(r, resolved), List.of(), cx.user()).forEach(r::error);
                inFile.add(r.get("legacyId").toLowerCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        Map<String, String> created = new HashMap<>();
        for (ImportRow r : rows) {
            String m = r.opt("manager");
            String resolved = m == null ? null : created.containsKey(m.toLowerCase(java.util.Locale.ROOT)) ? created.get(m.toLowerCase(java.util.Locale.ROOT)) : cx.resolve("EMPLOYEE", m).orElse(m);
            Doc d = engine.create("hcm", HcmDocTypes.EMPLOYEE, header(r, resolved), List.of(), cx.user());
            created.put(r.get("legacyId").toLowerCase(java.util.Locale.ROOT), d.number());
            r.ref(d.number());
        }
    }
}
