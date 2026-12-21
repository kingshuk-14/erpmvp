package com.alphaxine.alphavyne.platform.events.internal;

/** Sends one prepared webhook request and returns the HTTP status. Throws on a connection problem. */
public interface WebhookSender {
    /** @param hostListed true when the host is on the administrator's allow-list (then a private address is acceptable); otherwise private and loopback addresses are refused */
    int post(WebhookService.Request request, boolean hostListed);
}
