package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;

/** What CRM (and other modules) may ask of Sales: draft documents for a customer, and the customer's sales documents. Everything runs as the given user. */
public interface SalesApi {
    /** @param kind QUOTATION or ORDER; @param lines each with material, qty, uom and optionally unitPrice; @param storageLocation required for an order. */
    record DraftRequest(String kind, String companyCode, String plant, String storageLocation, String customer, String currency, String opportunity, List<Map<String, Object>> lines) {}

    /** Open (not yet delivered) quantity of one material on one sales order line. */
    record Demand(String order, String material, long openQtyMilli, String uom, String requestedDate) {}

    /** Open sales-order demand of a plant (orders that are open or partly delivered), limited to what the user may read. Production planning reads this. */
    List<Demand> openDemand(String plant, Principal by);

    /** Creates a draft quotation or sales order (the user reviews and confirms it in Sales) and returns its number. */
    String createDraft(DraftRequest request, Principal by);

    /** The customer's quotations, orders, deliveries and billings (number, status, amount), newest first, limited to what the user may read. */
    Map<String, List<Map<String, Object>>> customerDocuments(String customer, Principal by);

    /** The open line of a sales order for one material in a plant, if the user may read it and it is still open (production orders pegged to a sales order are checked against it). */
    default java.util.Optional<Demand> openLine(String order, String material, String plant, Principal by) {
        return openDemand(plant, by).stream().filter(d -> d.order().equals(order) && d.material().equals(material)).findFirst();
    }

    /** True when the sales order has any line open in the plant. */
    default boolean hasOpenOrder(String order, String plant, Principal by) { return openDemand(plant, by).stream().anyMatch(d -> d.order().equals(order)); }
}
