package com.alphaxine.alphavyne.platform.notify.api;

import java.util.Map;

/**
 * The notification framework (PLATFORM-116, 118). A module that needs to tell somebody something calls {@link #send} with a template family and variables; rules (Admin Console, Notifications)
 * do the same for events ("when a leave request is submitted, tell the manager"). Delivery is in-app and, if switched on, e-mail through the mail channel. Everything is OFF until
 * {@code notify.enabled} is set: with it off {@link #send} does nothing and returns {@link Result#OFF}.
 */
public interface NotifyApi {
    /**
     * @param family     template family (several languages share one family); a message without a template is not sent
     * @param user       login of the recipient (in-app inbox); may be null when only an e-mail address is known
     * @param email      address for e-mail delivery, or null
     * @param language   preferred language code, or null for notify.default_language
     * @param vars       placeholders of the template, e.g. employee, fromDate; nested maps are addressed as data.fromDate
     * @param dedupKey   a second message with the same key and recipient is dropped (events are delivered at least once)
     * @param mailKind   HR_NOTICE or ALERT: which sender identity of the mail channel is used
     */
    record Message(String family, String user, String email, String language, Map<String, Object> vars, String relatedKind, String relatedNumber, String dedupKey, String mailKind) {}

    /** @param inApp true if an in-app notification was created; @param email NOT_REQUESTED, SENT, or the reason it was not sent */
    record Result(boolean inApp, String email, String detail) {
        public static final Result OFF = new Result(false, "NOT_REQUESTED", "Notifications are switched off (notify.enabled).");
    }

    boolean enabled();

    Result send(Message m);
}
