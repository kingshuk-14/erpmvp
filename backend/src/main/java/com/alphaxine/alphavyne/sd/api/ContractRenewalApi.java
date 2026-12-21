package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;

/** Contracts and subscriptions that end soon, for the CRM renewal run (CRM-049). Read only; limited to what the user may read. */
public interface ContractRenewalApi {
    /** @param kind CONTRACT or SUBSCRIPTION; @param value target value (contract) or one period's amount (subscription), minor units. */
    record Expiring(String kind, String number, String customer, String currency, String endsOn, long value, String status) {}

    /** Active contracts and subscriptions that end on or before {@code upToIso} (and have not already ended before {@code fromIso}). */
    List<Expiring> endingBetween(String fromIso, String upToIso, Principal by);
}
