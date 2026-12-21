package com.alphaxine.alphavyne.platform.mail.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A-800 and A-802: shipped mail defaults (Microsoft 365 relay, per-kind identities with an unconfigured domain that fails closed), no-reply refused, cap 500, body retention 30 days. Fake SMTP only. */
class Wave9MailConfigTest {
    @Test void shippedDefaultsAreTheAgreedOnesAndNoSecretIsInThem() {
        MailChannelTest.Cfg c = new MailChannelTest.Cfg();
        assertFalse(c.bool("mail.enabled", null), "mail.enabled stays false");
        assertEquals("smtp.office365.com", c.string("mail.smtp.host", null));
        assertEquals(587L, c.number("mail.smtp.port", null));
        assertEquals("STARTTLS", c.string("mail.smtp.tls_mode", null));
        assertEquals("env:SMTP_PASSWORD", c.string("mail.smtp.password_ref", null), "a reference, never a value");
        assertEquals(500L, c.number("mail.daily_cap", null), "500 messages a day across all kinds");
        assertEquals(30L, c.number("mail.body_retention_days", null));
        assertTrue(c.bool("mail.require_reply_to", null));
        assertEquals("purchaseorders@" + MailConfigKeys.PLACEHOLDER_DOMAIN, c.string(MailDocTypes.senderKey(MailDocTypes.PURCHASE_ORDER), null));
        assertEquals("careers@" + MailConfigKeys.PLACEHOLDER_DOMAIN, c.string(MailDocTypes.senderKey(MailDocTypes.OFFER), null));
        assertEquals("hr@" + MailConfigKeys.PLACEHOLDER_DOMAIN, c.string(MailDocTypes.senderKey(MailDocTypes.HR_NOTICE), null));
        assertEquals("alerts@" + MailConfigKeys.PLACEHOLDER_DOMAIN, c.string(MailDocTypes.senderKey(MailDocTypes.ALERT), null));
        assertTrue(MailConfigKeys.PLACEHOLDER_DOMAIN.endsWith(".invalid"), "the reserved TLD can never be a real domain");
        assertTrue(MailConfigKeys.PLACEHOLDER_DOMAIN.indexOf("alphaxine") < 0, "the domain is not invented");
    }

    @Test void theDailyCapCountsEveryKindTogether() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailChannelTest.Env e = new MailChannelTest.Env(s);
            e.cfg.with("mail.daily_cap", 2L);
            assertEquals(MailResult.SENT, e.svc.send(MailChannelTest.po("")).status());
            assertEquals(MailResult.SENT, e.svc.send(com.alphaxine.alphavyne.platform.mail.api.MailRequest.byPerson(MailDocTypes.OFFER, List.of("cand@supplier.test"), "Offer", "Body", "OFFER", "1", "buyer1", null, "")).status());
            MailResult third = e.svc.send(com.alphaxine.alphavyne.platform.mail.api.MailRequest.byPerson(MailDocTypes.HR_NOTICE, List.of("x@supplier.test"), "Notice", "Body", "N", "1", "buyer1", null, ""));
            assertFalse(third.transmitted());
            assertTrue(third.detail().contains("daily cap of 2"), third.detail());
        }
    }

    @Test void theUnconfiguredDomainFailsClosed() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailChannelTest.Env e = new MailChannelTest.Env(s);
            e.cfg.with("mail.sender.purchase_order", "purchaseorders@" + MailConfigKeys.PLACEHOLDER_DOMAIN);
            MailResult r = e.svc.send(MailChannelTest.po(""));
            assertFalse(r.transmitted());
            assertTrue(r.detail().contains("placeholder"), r.detail());
            assertEquals(0, s.commands.size(), "nothing reached the wire");
            assertTrue(e.svc.status().get("problems").toString().contains("placeholder"), e.svc.status().toString());
        }
    }

    @Test void aNoReplyReplyToIsRefusedWhateverTheSpelling() throws Exception {
        for (String bad : new String[] {"no-reply@example.com", "noreply@example.com", "donotreply@example.com", "No-Reply.team@example.com", "do-not-reply@example.com", "NOREPLY+po@example.com"}) {
            try (FakeSmtpServer s = new FakeSmtpServer()) {
                MailChannelTest.Env e = new MailChannelTest.Env(s);
                e.cfg.with("mail.reply_to.purchase_order", bad);
                MailResult r = e.svc.send(MailChannelTest.po(""));
                assertFalse(r.transmitted(), bad);
                assertTrue(r.detail().contains("monitored human mailbox"), bad + ": " + r.detail());
                assertEquals(0, s.commands.size(), bad);
            }
        }
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailChannelTest.Env e = new MailChannelTest.Env(s);
            e.cfg.with("mail.reply_to.purchase_order", "purchasing-desk@example.com");
            assertEquals(MailResult.SENT, e.svc.send(MailChannelTest.po("")).status(), "a real mailbox is accepted");
        }
    }

    @Test void everyKindNeedsAReplyToWhileTheRuleIsOn() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailChannelTest.Env e = new MailChannelTest.Env(s);
            e.cfg.with("mail.reply_to.purchase_order", "");
            MailResult r = e.svc.send(MailChannelTest.po(""));
            assertFalse(r.transmitted());
            assertTrue(r.detail().contains("No reply-to"), r.detail());
            e.cfg.with("mail.require_reply_to", false);
            assertEquals(MailResult.SENT, e.svc.send(MailChannelTest.po("k2")).status());
        }
    }

    @Test void theAddressHelpersRecogniseNoReplyAndThePlaceholder() {
        assertTrue(MailAddress.noReply("noreply@x.com") && MailAddress.noReply("Do.Not.Reply@x.com") && !MailAddress.noReply("replies@x.com") && !MailAddress.noReply("hr@x.com"));
        assertTrue(MailAddress.placeholderDomain("a@b.invalid") && !MailAddress.placeholderDomain("a@b.com"));
    }
}
