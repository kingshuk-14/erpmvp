package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class FiPermissions implements PermissionProvider {
    public static final String ACCOUNT_READ = "fi.account.read";
    public static final String ACCOUNT_CREATE = "fi.account.create";
    public static final String PERIOD_READ = "fi.period.read";
    public static final String PERIOD_UPDATE = "fi.period.update";
    public static final String FISCAL_YEAR_CREATE = "fi.fiscal_year.create";
    public static final String JOURNAL_READ = "fi.journal.read";
    public static final String JOURNAL_POST = "fi.journal.post";
    public static final String JOURNAL_REVERSE = "fi.journal.reverse";
    public static final String REPORT_READ = "fi.report.read";
    public static final String INTEGRITY_READ = "fi.integrity.read";
    public static final String AUDIT_READ = "fi.audit.read";
    public static final String COMPANY_READ = "fi.company.read";
    public static final String COMPANY_CREATE = "fi.company.create";
    public static final String COMPANY_UPDATE = "fi.company.update";
    public static final String ACCOUNT_ASSIGN = "fi.account.assign";
    public static final String DETERMINATION_READ = "fi.determination.read";
    public static final String DETERMINATION_UPDATE = "fi.determination.update";
    public static final String DETERMINATION_SIMULATE = "fi.determination.simulate";
    public static final String OPEN_ITEM_READ = "fi.open_item.read";
    public static final String OPEN_ITEM_CLEAR = "fi.open_item.clear";
    public static final String RECONCILIATION_READ = "fi.reconciliation.read";
    public static final String YEAR_END_READ = "fi.year_end.read";
    public static final String YEAR_END_CLOSE = "fi.year_end.close";
    public static final String REVALUATION_RUN = "fi.revaluation.run";
    /** Data migration (cut-over): each importer is gated by its own permission in addition to migration.import.*. */
    public static final String COMPANY_IMPORT = "fi.company.import";
    public static final String ACCOUNT_IMPORT = "fi.account.import";
    public static final String OPENING_BALANCE_IMPORT = "fi.opening_balance.import";
    public static final String OPEN_ITEM_IMPORT = "fi.open_item.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(ACCOUNT_READ, "View the chart of accounts"),
                new PermissionDef(ACCOUNT_CREATE, "Add accounts to the chart of accounts"),
                new PermissionDef(PERIOD_READ, "View fiscal periods"),
                new PermissionDef(PERIOD_UPDATE, "Open or close fiscal periods"),
                new PermissionDef(FISCAL_YEAR_CREATE, "Create fiscal years"),
                new PermissionDef(JOURNAL_READ, "View journal entries"),
                new PermissionDef(JOURNAL_POST, "Post journal entries"),
                new PermissionDef(JOURNAL_REVERSE, "Reverse journal entries"),
                new PermissionDef(REPORT_READ, "View trial balance, general ledger and financial statements"),
                new PermissionDef(INTEGRITY_READ, "Run the ledger integrity (hash chain) check"),
                new PermissionDef(AUDIT_READ, "View the Finance audit log"),
                new PermissionDef(COMPANY_READ, "View the company codes set up in Finance"),
                new PermissionDef(COMPANY_CREATE, "Set up Finance for a company code (currencies, fiscal calendar, chart assignment)"),
                new PermissionDef(COMPANY_UPDATE, "Change a company code's Finance settings (retained-earnings account)"),
                new PermissionDef(ACCOUNT_ASSIGN, "Assign accounts to a company code's chart of accounts"),
                new PermissionDef(DETERMINATION_READ, "View business events and account-determination rules"),
                new PermissionDef(DETERMINATION_UPDATE, "Create, change and switch off account-determination rules"),
                new PermissionDef(DETERMINATION_SIMULATE, "Run the posting simulator (no data is written)"),
                new PermissionDef(OPEN_ITEM_READ, "View AP / AR open items"),
                new PermissionDef(OPEN_ITEM_CLEAR, "Clear AP / AR open items against each other"),
                new PermissionDef(RECONCILIATION_READ, "View the sub-ledger to general-ledger reconciliation"),
                new PermissionDef(YEAR_END_READ, "View the year-end close preview and history"),
                new PermissionDef(YEAR_END_CLOSE, "Close a fiscal year (P&L to retained earnings, periods locked)"),
                new PermissionDef(REVALUATION_RUN, "Preview and run the foreign-currency revaluation of open items"),
                new PermissionDef(COMPANY_IMPORT, "Data migration: switch Finance on for company codes from a CSV (also needs migration.import.*)"),
                new PermissionDef(ACCOUNT_IMPORT, "Data migration: import the chart of accounts from a CSV (also needs migration.import.*)"),
                new PermissionDef(OPENING_BALANCE_IMPORT, "Data migration: post opening-balance documents from a CSV (also needs migration.import.*)"),
                new PermissionDef(OPEN_ITEM_IMPORT, "Data migration: post AP / AR open items from a CSV (also needs migration.import.*)"));
    }
}
