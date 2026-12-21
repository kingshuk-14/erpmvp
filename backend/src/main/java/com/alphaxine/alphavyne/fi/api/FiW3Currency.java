package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/** Gap wave 3 Finance, currency (FI-142): translation of a company's ledger into another currency with the cumulative translation adjustment. Report only: nothing is posted. No rate type ships. */
public final class FiW3Currency {
    private FiW3Currency() {}

    public static final String CFG_TRANSLATION = "fi.translation.enabled", CFG_CLOSING_TYPE = "fi.translation.closing_rate_type", CFG_AVERAGE_TYPE = "fi.translation.average_rate_type",
            CFG_HISTORICAL_TYPE = "fi.translation.historical_rate_type";
    public static final String P_TRANSLATION_REPORT = "fi.translation.report";
    /** FI-016: account currency. */
    public static final String ACCOUNT_CURRENCY = "FI_ACCOUNT_CURRENCY", CFG_ACCOUNT_CURRENCY = "fi.account.currency.enabled", P_ACCOUNT_CURRENCY_REPORT = "fi.accountcurrency.report";

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("fi", ACCOUNT_CURRENCY, "Account currency (FI-016): for one account, SINGLE_CURRENCY allows postings only in the currency named (the bank account of a foreign-currency balance), LOCAL_ONLY allows only the company currency. "
                + "Enforced while fi.account.currency.enabled is on, for every posting except opening, migration and closing entries. An account without a row is unrestricted. None ship",
                List.of(new Field("account", "Account (6 digits)", Type.TEXT, true), new Field("mode", "SINGLE_CURRENCY or LOCAL_ONLY", Type.TEXT, true), new Field("currency", "Currency (SINGLE_CURRENCY)", Type.TEXT, false),
                        new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false)), "accountcurrencies"));
    }

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ACCOUNT_CURRENCY_REPORT, "View the balance of an account by transaction currency next to its local value, and the postings that break the account's currency setting"),
                new PermissionDef(P_TRANSLATION_REPORT, "View the trial balance of a company translated into another currency (assets and liabilities at closing rate, income and expense at average rate, equity at historical rate, difference as cumulative translation adjustment)"));
    }
}
