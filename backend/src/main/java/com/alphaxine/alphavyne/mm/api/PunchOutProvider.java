package com.alphaxine.alphavyne.mm.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * Adapter to a supplier's punch-out catalogue (MM-010): the buyer is sent to the supplier's shop, shops there and the cart comes back. Real adapters (cXML or OCI over the
 * network) need supplier credentials and a network connection and are NOT shipped (see approval A-120); the built-in STUB reads a canned cart and contacts nobody.
 */
public interface PunchOutProvider {
    record Setup(String vendor, String endpoint, String buyerIdentity, String sessionRef) {}

    /** Where to send the buyer. */
    record Session(String sessionRef, String url) {}

    /** One line of the returned cart: the supplier's article number, quantity and the price the supplier quoted (minor units). */
    record CartLine(String sku, String description, String uom, BigDecimal qty, long unitPrice, String currency) {}

    String id();

    Session start(Setup setup);

    /** Parses the payload the supplier posted back into cart lines; throws IllegalArgumentException with a readable message when it is malformed. */
    List<CartLine> parseReturn(String payload);
}
