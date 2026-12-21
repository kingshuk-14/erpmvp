package com.alphaxine.alphavyne.platform.mail.api;

import java.util.List;

/**
 * The kinds of mail the channel knows. The sender identity is configured per kind (mail.sender.&lt;kind&gt;, mail.reply_to.&lt;kind&gt;); a kind
 * without a sender identity is refused (fail closed), there is no default sender.
 */
public final class MailDocTypes {
    public static final String PURCHASE_ORDER = "PURCHASE_ORDER", OFFER = "OFFER", HR_NOTICE = "HR_NOTICE", ALERT = "ALERT", SALES_DOCUMENT = "SALES_DOCUMENT";
    public static final List<String> ALL = List.of(PURCHASE_ORDER, OFFER, HR_NOTICE, ALERT, SALES_DOCUMENT);

    /** Configuration keys that other modules' adapters read (the channel's own keys live in the platform). */
    public static final String ALERT_RECIPIENTS_KEY = "mail.alert.recipients", HANDOFF_PROVISIONING_KEY = "mail.handoff.provisioning_to", HANDOFF_ACCESS_KEY = "mail.handoff.access_control_to";

    private MailDocTypes() {}

    public static boolean known(String t) { return t != null && ALL.contains(t); }

    /** Configuration key of the sender identity of a kind. */
    public static String senderKey(String type) { return "mail.sender." + type.toLowerCase(java.util.Locale.ROOT); }

    /** Configuration key of the reply-to address of a kind. */
    public static String replyToKey(String type) { return "mail.reply_to." + type.toLowerCase(java.util.Locale.ROOT); }
}
