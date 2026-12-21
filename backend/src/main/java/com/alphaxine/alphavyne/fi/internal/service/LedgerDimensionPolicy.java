package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import java.util.List;
import java.util.Map;

/**
 * What the ledger does with the dimensions of a draft (A-1300). The single hook {@link LedgerService} calls before it converts a draft to journal lines.
 * {@link #OFF} is the policy of every ledger that has not switched the feature on: it throws the dimensions away, so the lines, the hash and the stored rows are those of today.
 */
public interface LedgerDimensionPolicy {
    /** Feature off: dimensions of a draft are dropped without a trace. */
    LedgerDimensionPolicy OFF = new LedgerDimensionPolicy() {
        @Override public boolean enabled(String companyCode) { return false; }

        @Override public Draft prepare(Company company, Draft draft, Map<String, Account> accounts, List<String> errors) { return withoutDimensions(draft); }
    };

    boolean enabled(String companyCode);

    /**
     * The draft with its dimensions derived and checked (switch on) or removed (switch off). Problems are added to {@code errors}; nothing is written.
     * Entries of type CLOSING and reversals do not pass through here: a reversal repeats the dimensions of the entry it reverses.
     */
    Draft prepare(Company company, Draft draft, Map<String, Account> accounts, List<String> errors);

    /** What a request-wide cost object (request level ledger dimensions) gives to the line of one account: the dimensions the account does not forbid. */
    interface Inheritance { com.alphaxine.alphavyne.fi.api.LineDimensions of(String account, com.alphaxine.alphavyne.fi.api.LineDimensions inherited); }

    /** Switch off: nothing is inherited. */
    default Inheritance inheritance(String companyCode, Map<String, Account> accounts) { return (a, d) -> null; }

    static Draft withoutDimensions(Draft d) {
        if (d.lines() == null || d.lines().stream().noneMatch(l -> l != null && l.dims() != null)) return d;
        return new Draft(d.companyCode(), d.date(), d.type(), d.scope(), d.narration(), d.reference(),
                d.lines().stream().map(l -> l == null ? null : l.withDims(null)).toList(), d.reversalOf());
    }
}
