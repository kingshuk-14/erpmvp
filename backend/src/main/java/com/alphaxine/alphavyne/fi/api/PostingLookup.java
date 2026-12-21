package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;

/**
 * Read-only view of what the ledger holds for a business document, for reconciliation reports of other modules (WP-14). It answers from the source-document register and the
 * journal; it never posts and never changes anything. Amounts are integer minor units of the company's local currency.
 */
public interface PostingLookup {
    /** A business document and the business event whose posting is wanted. */
    record Source(String module, String type, String id, String event) {
        public String key() { return module + ":" + type + ":" + id + ":" + event; }
    }

    /**
     * @param expenseNet debit minus credit on accounts of type EXPENSE in that accounting document (what the document charged as cost); zero when the document was reversed
     * @param reversed   true when a reversal document exists
     */
    record Posted(String entryNumber, LocalDate date, String event, long expenseNet, boolean reversed) {}

    /** The postings found, by {@link Source#key()}; a source with no posting is simply absent. */
    Map<String, Posted> posted(String companyCode, Collection<Source> sources);
}
