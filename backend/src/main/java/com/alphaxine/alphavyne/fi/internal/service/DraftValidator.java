package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Pure structural validation of a draft entry (everything that needs no exchange rate). Returns every problem found. */
public final class DraftValidator {
    private DraftValidator() {}

    public static final long MAX_AMOUNT = 1_000_000_000_000_000L;   // 10^15 minor units
    public static final int MAX_LINES = 500;

    /** Who is posting: decides which accounts and entry types are allowed. */
    public enum Kind {
        /** A person keying a journal: no reconciliation accounts, no reversal / closing types. */
        MANUAL,
        /** Trusted FI-internal callers (posting engine, demo loader): reconciliation accounts allowed. */
        SYSTEM,
        /** The reversal routine. */
        REVERSAL,
        /** The year-end routine. */
        CLOSING
    }

    public record Context(Company company, Map<String, Account> accounts, Set<String> assigned, Map<String, FiscalPeriod> periods,
                          Kind kind, Predicate<String> currencyExists, BiPredicate<String, String> partnerHasRole) {}

    public static List<String> validate(Draft d, Context cx) {
        List<String> errors = new ArrayList<>();
        Company co = cx.company();

        if (d.date() == null) {
            errors.add("Posting date is missing or invalid.");
        } else {
            String pid = FiscalCalendar.periodIdOf(d.date());
            FiscalPeriod p = cx.periods().get(pid);
            if (p == null) errors.add("No fiscal period exists for " + pid + ". Add the fiscal year first.");
            else if (p.status() != PeriodStatus.OPEN) errors.add("Fiscal period " + pid + " is closed.");
        }

        if (d.scope() == null) errors.add("Ledger scope must be ALL, IND_AS or US_GAAP.");
        EntryType t = d.type();
        boolean typeOk = t != null && switch (cx.kind()) {
            case MANUAL, SYSTEM -> t != EntryType.REVERSAL && t != EntryType.CLOSING;
            case REVERSAL -> t == EntryType.REVERSAL;
            case CLOSING -> t == EntryType.CLOSING;
        };
        if (!typeOk) errors.add("Entry type is invalid.");
        if (d.narration() == null || d.narration().isBlank()) errors.add("Narration is required.");

        List<Draft.DraftLine> lines = d.lines() == null ? List.of() : d.lines();
        if (lines.size() < 2) errors.add("An entry needs at least two lines.");
        if (lines.size() > MAX_LINES) errors.add("An entry cannot have more than " + MAX_LINES + " lines.");

        for (int i = 0; i < Math.min(lines.size(), MAX_LINES); i++) {
            Draft.DraftLine l = lines.get(i);
            int n = i + 1;
            Account acc = l == null || l.account() == null ? null : cx.accounts().get(l.account());
            if (acc == null) errors.add("Line " + n + ": account is missing or does not exist.");
            else if (acc.group()) errors.add("Line " + n + ": " + acc.code() + " is a group account and cannot be posted to.");
            else if (!acc.active()) errors.add("Line " + n + ": account " + acc.code() + " is inactive.");
            else if (!cx.assigned().contains(acc.code())) {
                errors.add("Line " + n + ": account " + acc.code() + " is not assigned to company code " + co.code() + ".");
            } else if (acc.reconType() != null) {
                reconChecks(errors, cx, d, l, acc, n);
            } else if (l.partner() != null && !l.partner().isBlank()) {
                errors.add("Line " + n + ": a business partner can only be given on a reconciliation account line.");
            }

            long debit = l == null ? 0 : l.debitOrZero();
            long credit = l == null ? 0 : l.creditOrZero();
            if (debit < 0 || credit < 0) {
                errors.add("Line " + n + ": amounts must be valid non-negative values.");
            } else if (debit > MAX_AMOUNT || credit > MAX_AMOUNT) {
                errors.add("Line " + n + ": amount exceeds the maximum supported value.");
            } else if (debit > 0 && credit > 0) {
                errors.add("Line " + n + ": a line cannot carry both a debit and a credit.");
            } else if (debit == 0 && credit == 0) {
                errors.add("Line " + n + ": amount is zero.");
            }

            if (l != null && l.currency() != null && !l.currency().isBlank() && !cx.currencyExists().test(l.currency())) {
                errors.add("Line " + n + ": currency " + l.currency() + " is unknown or inactive.");
            }
            if (l != null && l.rate() != null) {
                boolean foreign = l.currency() != null && !l.currency().isBlank() && !l.currency().equals(co.localCurrency());
                if (l.rate().signum() <= 0) errors.add("Line " + n + ": exchange rate must be greater than zero.");
                else if (!foreign && l.rate().compareTo(BigDecimal.ONE) != 0) {
                    errors.add("Line " + n + ": an exchange rate applies only to a foreign-currency line.");
                }
            }
        }
        return errors;
    }

    private static void reconChecks(List<String> errors, Context cx, Draft d, Draft.DraftLine l, Account acc, int n) {
        if (cx.kind() == Kind.MANUAL) {
            errors.add("Line " + n + ": " + acc.code() + " is a " + acc.reconType() + " reconciliation account; post through the "
                    + (acc.reconType().equals("AR") ? "billing / receipt" : "invoice / payment") + " process, not by manual journal.");
            return;
        }
        if (d.scope() != null && d.scope() != EntryScope.ALL) {
            errors.add("Line " + n + ": postings to reconciliation account " + acc.code() + " must have ledger scope ALL.");
        }
        String partner = l.partner();
        if (partner == null || partner.isBlank()) {
            errors.add("Line " + n + ": reconciliation account " + acc.code() + " needs a business partner.");
        } else if (cx.kind() != Kind.REVERSAL && !cx.partnerHasRole().test(partner, acc.reconType().equals("AR") ? "CUSTOMER" : "VENDOR")) {
            errors.add("Line " + n + ": business partner " + partner + " does not exist or is not a "
                    + (acc.reconType().equals("AR") ? "customer" : "vendor") + ".");
        }
    }
}
