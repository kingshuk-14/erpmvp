package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HrOutboundAdapter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Real transport for the HR hand-offs, through the one e-mail channel (WP-08). It serves a channel only while mail.enabled is on:
 * EMAIL: an offer letter, and only when a person is signed in and pressing send (the offer's Send action or a retry); bulk candidate mail (nurturing, A-601) and any other
 * candidate message is refused here, so it stays NOT_TRANSMITTED as before. PROVISIONING and ACCESS_CONTROL: an internal notice to the addresses configured in
 * mail.handoff.provisioning_to / mail.handoff.access_control_to (own domains only); with no address configured the channel is not served and the request is only recorded.
 * JOB_BOARD and SOCIAL are never served.
 */
@Component
public class MailOutboundAdapter implements HrOutboundAdapter {
    private final MailApi mail;
    private final ConfigApi config;

    public MailOutboundAdapter(MailApi mail, ConfigApi config) { this.mail = mail; this.config = config; }

    private List<String> recipients(String channel) {
        String key = "PROVISIONING".equals(channel) ? MailDocTypes.HANDOFF_PROVISIONING_KEY : "ACCESS_CONTROL".equals(channel) ? MailDocTypes.HANDOFF_ACCESS_KEY : null;
        return key == null ? List.of() : config.stringList(key, null).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Override
    public boolean supports(String channel) {
        if (!mail.enabled()) return false;
        return "EMAIL".equals(channel) || (("PROVISIONING".equals(channel) || "ACCESS_CONTROL".equals(channel)) && !recipients(channel).isEmpty());
    }

    @Override
    public Result deliver(Message m) {
        MailRequest req;
        if ("EMAIL".equals(m.channel())) {
            if (!"OFFER".equals(m.relatedKind())) return new Result(false, null, "Only offer letters are e-mailed; bulk candidate e-mail is not built (approval A-601); recorded only.");
            String person;
            try { person = CurrentUser.require().username(); } catch (PlatformException e) { return new Result(false, null, "Not e-mailed: no person is pressing send."); }
            req = MailRequest.byPerson(MailDocTypes.OFFER, List.of(m.target() == null ? "" : m.target()), m.subject(), m.body(), m.relatedKind(), m.relatedNumber(), person, null, MailDocTypes.OFFER + "|" + m.relatedKind() + "|" + m.relatedNumber());
        } else {
            req = MailRequest.internal(MailDocTypes.HR_NOTICE, recipients(m.channel()), m.subject(), m.body(), m.relatedKind(), m.relatedNumber(), MailDocTypes.HR_NOTICE + "|" + m.channel() + "|" + m.relatedNumber() + "|" + m.subject());
        }
        MailResult r = mail.send(req);
        if (MailResult.FAILED.equals(r.status())) throw new IllegalStateException(r.detail());   // HcmCore records the request as FAILED with this message
        return new Result(r.transmitted(), r.providerMessageId().isEmpty() ? null : r.providerMessageId(), r.detail().isEmpty() ? (r.transmitted() ? "E-mailed." : r.status()) : r.detail());
    }
}
