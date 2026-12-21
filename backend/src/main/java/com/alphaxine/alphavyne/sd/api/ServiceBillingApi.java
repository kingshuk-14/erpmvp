package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * What Project System asks of Sales for billing that does not come from a delivery (A-1301): a draft service invoice whose lines name the source they bill (a timesheet line, a plan
 * schedule line). Every source key is claimed in the same transaction as the draft, so a source can never be on two invoices: the claim is a row with a unique key. The draft is posted
 * (or discarded) by a Sales user; discarding or cancelling releases the sources.
 */
public interface ServiceBillingApi {
    /** @param sourceKey unique key of what is billed (blank for a line that bills no tracked source); @param tax entered, not calculated (approval A-17, A-32). */
    record Line(String description, long qtyMilli, long unitPrice, long net, long tax, String sourceKey, String wbs) {}

    record Draft(String companyCode, String customer, LocalDate date, String currency, String project, String revenueContract, String source, String runRef, String reference, LocalDate periodFrom, LocalDate periodTo, List<Line> lines) {}

    /** Creates the draft and claims every source key; throws a 409 if one is already claimed by a draft or a posted invoice. Needs sd.service_billing.enabled. */
    String createDraft(Draft draft, Principal by);

    /** Source keys that are claimed (held by a draft or billed) and start with the prefix. */
    Set<String> claimedKeys(String prefix);
}
