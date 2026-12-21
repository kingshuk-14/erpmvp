package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Checks of the wave B1 posting-control records (FI-005, FI-006, FI-014, FI-145). Registered as components. */
public final class PostingControlValidators {
    private PostingControlValidators() {}

    private static Account postable(LedgerStore ledger, String code, List<String> e) {
        Account a = ledger.accounts().stream().filter(x -> x.code().equals(code)).findFirst().orElse(null);
        if (a == null) e.add("The account " + code + " does not exist in the chart.");
        else if (a.group()) e.add("Account " + code + " is a group account; use a postable account.");
        return a;
    }

    @org.springframework.stereotype.Component
    public static class PeriodRuleValidator implements RefValidator {
        static final Set<String> TOKENS = Set.of("ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE", "AR", "AP");

        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB1.POSTING_PERIOD_RULE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (!TOKENS.contains(cx.code())) e.add("The code must be an account type (ASSET, LIABILITY, EQUITY, INCOME, EXPENSE) or a sub-ledger type (AR, AP).");
            LocalDate from = null, to = null;
            try { String f = Data.str(cx.data(), "openFrom"); if (f != null && !f.isBlank()) from = LocalDate.parse(f); } catch (RuntimeException x) { e.add("Open from is not a date."); }
            try { String t = Data.str(cx.data(), "openTo"); if (t != null && !t.isBlank()) to = LocalDate.parse(t); } catch (RuntimeException x) { e.add("Open to is not a date."); }
            if (from != null && to != null && to.isBefore(from)) e.add("Open to is before open from.");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class ReconAccountValidator implements RefValidator {
        private final LedgerStore ledger;
        public ReconAccountValidator(LedgerStore ledger) { this.ledger = ledger; }

        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB1.RECON_ACCOUNT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Account a = postable(ledger, cx.code(), e);
            if (a != null && a.reconType() != null) e.add("Account " + cx.code() + " is already an " + a.reconType() + " reconciliation account of Finance; it needs no entry here.");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class FieldStatusValidator implements RefValidator {
        private final LedgerStore ledger;
        public FieldStatusValidator(LedgerStore ledger) { this.ledger = ledger; }

        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB1.FIELD_STATUS; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            postable(ledger, cx.code(), e);
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class LimitValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB1.POSTING_LIMIT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (Data.lng(cx.data(), "maxAmount") <= 0) e.add("The limit must be a positive amount in minor units.");
            String f = Data.str(cx.data(), "accountFrom"), t = Data.str(cx.data(), "accountTo");
            if (f != null && !f.isBlank() && !f.matches("[1-5][0-9]{5}")) e.add("From account must be a six-digit account code.");
            if (t != null && !t.isBlank() && !t.matches("[1-5][0-9]{5}")) e.add("To account must be a six-digit account code.");
            if (f != null && t != null && !f.isBlank() && !t.isBlank() && f.compareTo(t) > 0) e.add("From account is after to account.");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class ReversalReasonValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB1.REVERSAL_REASON; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String n = Data.str(cx.data(), "name");
            if (n == null || n.isBlank()) e.add("A reversal reason needs a name.");
            else if (n.length() > 80) e.add("The name is at most 80 characters.");
            return e;
        }
    }
}
