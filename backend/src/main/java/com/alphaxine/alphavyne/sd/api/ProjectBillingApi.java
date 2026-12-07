package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;

/**
 * What Project System asks of Sales billing (PS-003): an invoice that does not come from a delivery (advance, stage payment, retention release). Sales posts it to the customer
 * receivable with the SALES_BILLING event and keeps the billing document; tax amounts are entered by the caller, nothing is calculated here (approval A-17, A-32).
 */
public interface ProjectBillingApi {
    record Invoice(String companyCode, LocalDate date, String currency, String customer, long net, long tax, String project, String plan, String kind, String reference, String text) {}

    record Issued(String number, String fiNumber) {}

    Issued issue(Invoice invoice, Principal by);

    /** Reverses the accounting document of a project invoice that has not been paid or credited. */
    void cancel(String number, String reason, Principal by);
}
