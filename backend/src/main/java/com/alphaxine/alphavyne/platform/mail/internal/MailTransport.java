package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.mail.api.MailRequest.Attachment;
import java.util.List;

/** One way of handing a message to a provider. SMTP and an HTTP relay ship; another provider is another implementation (no credentials are built in). */
public interface MailTransport {
    /** Value of mail.transport this transport serves (upper case). */
    String name();

    /** Problems with the configuration that make every send fail, or an empty list. Checked without connecting anywhere. */
    List<String> configProblems(MailSettings s);

    /** @return the provider's id for the accepted message. @throws MailTransportException when the provider did not accept it. */
    String send(MailSettings s, Outgoing m) throws MailTransportException;

    record Outgoing(String fromName, String fromAddress, String replyTo, List<String> to, String subject, String body, Attachment attachment, String messageId) {}

    class MailTransportException extends Exception {
        private final boolean transientFailure;

        public MailTransportException(String message, boolean transientFailure) { super(message); this.transientFailure = transientFailure; }

        public MailTransportException(String message, boolean transientFailure, Throwable cause) { super(message, cause); this.transientFailure = transientFailure; }

        /** True for 4xx / network problems (trying again later may work), false for a refusal. Either way the delivery is FAILED and a person can retry. */
        public boolean transientFailure() { return transientFailure; }
    }
}
