package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Adds accounts to the chart of accounts (6-digit codes, first digit 1 to 5, under an existing group account) and optionally assigns them to a company code. */
@Component
public class GlAccountImporter implements ImportHandler {
    private final LedgerService ledger;

    public GlAccountImporter(LedgerService ledger) { this.ledger = ledger; }

    @Override public String code() { return "GL_ACCOUNT"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "Chart of accounts"; }

    @Override public String description() {
        return "Adds accounts to the shared chart. The code must be 6 digits starting with 1-5 and fall under an existing group account; every account needs an Ind AS and a US GAAP reporting line (see the Finance setup page). "
                + "AR / AP reconciliation accounts carry reconType. Accounts are never deleted, so this importer cannot be rolled back; unused accounts can be left unassigned.";
    }

    @Override public int order() { return 40; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("code", "Account", "6 digits, first digit 1 (assets) to 5 (expenses)", "110150"),
                ImportColumn.req("name", "Name", "Account name", "Tooling (demo)"),
                ImportColumn.req("indAsLine", "Ind AS line", "Reporting line key of the Ind AS statements, for example PPE", "PPE"),
                ImportColumn.req("gaapLine", "US GAAP line", "Reporting line key of the US GAAP statements, for example G_PPE", "G_PPE"),
                ImportColumn.opt("reconType", "Reconciliation type", "AR or AP for a customer / vendor control account; empty otherwise", ""),
                ImportColumn.opt("companyCode", "Assign to company", "Company code (set up in Finance) that may post to the account; empty = shared master only", "C100"));
    }

    @Override public List<String> keyColumns() { return List.of("code"); }

    @Override public String permission() { return FiPermissions.ACCOUNT_IMPORT; }

    private static NewAccount account(ImportRow r) { return new NewAccount(r.get("code"), r.get("name"), r.get("indAsLine"), r.get("gaapLine"), r.opt("reconType")); }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            List<String> errs = ledger.checkNewAccount(account(r), r.opt("companyCode"));
            errs.forEach(r::error);
            if (errs.isEmpty()) inFile.add(r.get("code"));
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) r.ref(ledger.addAccount(account(r), r.opt("companyCode"), cx.user().username()).code());
    }
}
