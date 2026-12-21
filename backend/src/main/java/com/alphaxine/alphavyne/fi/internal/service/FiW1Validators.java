package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Checks of the gap wave 1 Finance records. Registered as components. */
public final class FiW1Validators {
    private FiW1Validators() {}

    static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    @org.springframework.stereotype.Component
    public static class ReportScheduleValidator implements RefValidator {
        private final LedgerStore ledger;
        private final ScheduledReportService reports;
        public ReportScheduleValidator(LedgerStore ledger, ScheduledReportService reports) { this.ledger = ledger; this.reports = reports; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW1.REPORT_SCHEDULE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String company = Data.str(cx.data(), "companyCode"), report = Data.str(cx.data(), "report"), to = Data.str(cx.data(), "recipients");
            if (company == null || ledger.company(company).isEmpty()) e.add("Company code " + company + " is not set up in Finance.");
            if (!reports.known(report)) e.add("There is no report " + report + "; the ids are " + reports.catalogue().stream().map(m -> String.valueOf(m.get("id"))).toList() + ".");
            long day = cx.data().get("dayOfMonth") == null ? 0 : Data.lng(cx.data(), "dayOfMonth");
            if (day < 1 || day > 28) e.add("The day of the month must be between 1 and 28.");
            int n = 0;
            if (to != null) for (String a : to.split("[,;\\s]+")) { if (a.isBlank()) continue; n++; if (!EMAIL.matcher(a.trim()).matches()) e.add("\"" + a + "\" is not an e-mail address."); }
            if (n == 0) e.add("Give at least one recipient.");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class AccountControlValidator implements RefValidator {
        private final LedgerStore ledger;
        public AccountControlValidator(LedgerStore ledger) { this.ledger = ledger; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW1.ACCOUNT_CONTROL; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String account = Data.str(cx.data(), "account"), company = Data.str(cx.data(), "companyCode");
            if (account == null || ledger.accounts().stream().noneMatch(a -> a.code().equals(account))) e.add("Account " + account + " does not exist in the chart of accounts.");
            if (company != null && !company.isBlank() && ledger.company(company).isEmpty()) e.add("Company code " + company + " is not set up in Finance.");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class AccountGroupValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW1.ACCOUNT_GROUP; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String from = Data.str(cx.data(), "numberFrom"), to = Data.str(cx.data(), "numberTo");
            if (from == null || to == null || from.compareTo(to) > 0) e.add("The first account number must not be above the last.");
            return e;
        }
    }
}
