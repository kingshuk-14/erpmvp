package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import java.util.List;
import java.util.Map;

/**
 * Company-defined posting controls (wave B1: FI-005 posting window per account type, FI-006 field status, FI-014 reconciliation accounts, FI-145 posting limits). The single hook
 * {@link LedgerService} calls before it writes anything. {@link #OFF} is the policy of every ledger that has not switched a control on: it checks nothing and reads nothing.
 */
public interface PostingControlPolicy {
    PostingControlPolicy OFF = new PostingControlPolicy() {
        @Override public void checkDraft(Company company, Draft draft, DraftValidator.Kind kind, Map<String, Account> accounts, String user, List<String> errors) {}

        @Override public void checkLines(Company company, Draft draft, DraftValidator.Kind kind, List<JournalLine> lines, Map<String, Account> accounts, String user, List<String> errors) {}
    };

    /** Before conversion: posting window per account type, reconciliation accounts, field status. Problems are added to {@code errors}. */
    void checkDraft(Company company, Draft draft, DraftValidator.Kind kind, Map<String, Account> accounts, String user, List<String> errors);

    /** After conversion to local amounts: posting limits. */
    void checkLines(Company company, Draft draft, DraftValidator.Kind kind, List<JournalLine> lines, Map<String, Account> accounts, String user, List<String> errors);
}
