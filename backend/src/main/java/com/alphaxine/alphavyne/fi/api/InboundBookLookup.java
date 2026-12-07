package com.alphaxine.alphavyne.fi.api;

import java.util.Optional;

/**
 * Lets Finance compare a manually captured inbound tax document (TAXINBOUND) with what is booked, without reading another module's data. A module that holds the booked
 * document (for example Materials, vendor invoices) publishes an implementation. Nothing is validated against any government portal.
 */
public interface InboundBookLookup {
    /** What the books hold for a supplier document. Amounts are minor units of {@code currency}. */
    record Booked(String documentKind, String documentNumber, String currency, long netMinor, long taxMinor, String status) {}

    /** @param supplierReference the supplier's own document number as captured; @param partnerId the supplier business partner number */
    Optional<Booked> find(String companyCode, String partnerId, String supplierReference);
}
