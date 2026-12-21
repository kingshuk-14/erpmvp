package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.PoTransmission;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel.DocumentMail;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Connects the purchase order send (WP-09) to the transactional e-mail channel (WP-08). Available only while {@code mail.enabled} is on; otherwise the placeholder answers and nothing
 * is marked. The sender is the person pressing send (the current principal); the channel is idempotent per order, so a second send of an order already SENT is refused by it unless the
 * delivery log is used to retry. The order is marked transmitted by PoPdfService only when this returns {@code sent = true}, i.e. the provider accepted the message.
 */
@Component
public class MailPoTransmission implements PoTransmission {
    private final MailApi mail;
    private final DocumentMailChannel channel;

    public MailPoTransmission(MailApi mail, DocumentMailChannel channel) { this.mail = mail; this.channel = channel; }

    @Override public boolean available() { return mail.enabled(); }

    @Override
    public Outcome send(Message m) {
        // bean order is not defined: PoPdfService falls back to the first channel when none is available, so this one must answer honestly when the channel is off
        if (!available()) return new Outcome(false, null, "The e-mail channel is switched off (mail.enabled), so nothing was sent. Download the PDF and send it to the vendor yourself.");
        MailResult r = channel.send(new DocumentMail(MailDocTypes.PURCHASE_ORDER, List.of(m.toAddress()), m.subject(), m.body(), "MM_PO", m.po(), m.filename(), "application/pdf", m.pdf(), false),
                CurrentUser.require());
        String ref = r.providerMessageId() == null || r.providerMessageId().isBlank() ? (r.deliveryId() > 0 ? "delivery " + r.deliveryId() : null) : r.providerMessageId();
        return new Outcome(r.transmitted(), ref, r.detail() == null || r.detail().isBlank() ? r.status() : r.detail());
    }
}
