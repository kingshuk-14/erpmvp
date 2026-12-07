package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;

/**
 * Books the value of a goods issue as actual cost on the cost object it was charged to (MM-014). The module that owns a kind of cost object implements this for its type
 * (Controlling does COST_CENTER; Project System, Production and Plant Maintenance implement PROJECT, PRODUCTION_ORDER and MAINTENANCE_ORDER for their own documents). It runs in the
 * transaction of the goods issue, after the accounting document was posted, so a refusal rolls the whole issue back. The ledger is not touched: the issue already posted it.
 */
public interface CostObjectBooking {
    record Booking(String companyCode, LocalDate date, String currency, String costObject, String wbs, long value, String reference, String text) {}

    /** The cost object type this implementation serves, as in the movement's or reservation's costObjectType. */
    String type();

    void book(Booking booking, Principal by);

    /**
     * Called when a goods issue to this type is saved (before any stock moves) so that what can be known without a value is refused early: the object exists and is open, the WBS element is
     * named. Whatever depends on the value (budget control) is checked by {@link #book}, which rolls the issue back. Default: no early check.
     */
    default void precheck(String companyCode, String costObject, String wbs) {}
}
