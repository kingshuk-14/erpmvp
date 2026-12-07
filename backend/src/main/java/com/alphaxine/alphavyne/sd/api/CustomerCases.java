package com.alphaxine.alphavyne.sd.api;

import java.util.List;
import java.util.Map;

/**
 * The service tickets a customer sees and raises in the customer portal (CRM-007). Sales owns the portal and its row isolation; CRM implements this interface, so the
 * module graph stays acyclic (crm depends on sd.api). Every call names the customer the signed-in portal login belongs to: an implementation must never return or
 * touch a ticket of another customer and must report one as not found.
 */
public interface CustomerCases {
    List<Map<String, Object>> tickets(String customer);

    /** The ticket with its public thread; {@code PlatformException.NotFound} if it is not this customer's. */
    Map<String, Object> ticket(String customer, String number);

    Map<String, Object> open(String customer, String username, String subject, String description, String priority);

    /** Adds the customer's message; a resolved ticket is reopened, a closed one refuses (raise a new ticket). */
    Map<String, Object> reply(String customer, String number, String username, String text);
}
