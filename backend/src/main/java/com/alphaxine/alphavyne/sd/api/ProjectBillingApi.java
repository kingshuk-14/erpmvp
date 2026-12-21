package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;

/**
 * What Project System asks of Sales billing (PS-003): an invoice that does not come from a delivery (advance, stage payment, retention release). Sales posts it to the customer
 * receivable with the SALES_BILLING event and keeps the billing document; tax amounts are entered by the caller, nothing is calculated here (approval A-17, A-32).
 */
public interface ProjectBillingApi {
    /**
     * @param retention          (A-32) with {@code retentionReceivable}: the retention withheld from this stage, booked to the RETENTION_RECEIVABLE key instead of being netted against revenue
     * @param retentionReceivable true when the retention is a separate receivable (config ps.billing.retention_receivable); on a RETENTION invoice it means the amount is released from that receivable
     * @param advanceReference   (A-32) the advance invoice this balance invoice recovers; the advance was taxed on receipt, so the balance invoice is for the value after recovery
     */
    record Invoice(String companyCode, LocalDate date, String currency, String customer, long net, long tax, String project, String plan, String kind, String reference, String text,
                   long retention, boolean retentionReceivable, String advanceReference) {
        public Invoice(String companyCode, LocalDate date, String currency, String customer, long net, long tax, String project, String plan, String kind, String reference, String text) {
            this(companyCode, date, currency, customer, net, tax, project, plan, kind, reference, text, 0L, false, null);
        }
    }

    record Issued(String number, String fiNumber) {}

    Issued issue(Invoice invoice, Principal by);

    /** A posted (not cancelled) project invoice as Sales holds it; the date is the billing date. */
    record Posted(String number, LocalDate date, String kind, long net, long tax, String plan, String currency, long retention) {
        public Posted(String number, LocalDate date, String kind, long net, long tax, String plan, String currency) { this(number, date, kind, net, tax, plan, currency, 0L); }

        /** Value of work billed: the invoiced net plus any retention booked to the retention receivable (revenue is recognised for both). */
        public long work() { return net + retention; }
    }

    /** Read only (WP-07): the posted project invoices of one project, in billing-date order. Cancelled invoices are not listed. */
    List<Posted> posted(String project);

    /** Reverses the accounting document of a project invoice that has not been paid or credited. */
    void cancel(String number, String reason, Principal by);
}
