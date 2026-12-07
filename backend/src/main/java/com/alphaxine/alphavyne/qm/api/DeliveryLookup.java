package com.alphaxine.alphavyne.qm.api;

import java.util.List;
import java.util.Optional;

/** What Quality Management asks Sales about a delivery named on a warranty claim. Implemented by Sales, so Quality does not depend on it. */
public interface DeliveryLookup {
    /** @param status the delivery's status (POSTED = goods issued); @param customer the customer number; @param deliveredOn the goods issue date (ISO); @param materials the materials on the delivery. */
    record Delivery(String number, String status, String customer, String deliveredOn, List<String> materials) {}

    Optional<Delivery> find(String reference);
}
