package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HrOutboundAdapter;
import com.alphaxine.alphavyne.hcm.internal.service.LogOnlyOutboundAdapter;
import com.alphaxine.alphavyne.hcm.internal.service.MailOutboundAdapter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.mail.internal.FakeSmtpServer;
import com.alphaxine.alphavyne.platform.mail.internal.MailChannelTest.Cfg;
import com.alphaxine.alphavyne.platform.mail.internal.MailConfigKeys;
import com.alphaxine.alphavyne.platform.mail.internal.MailLog;
import com.alphaxine.alphavyne.platform.mail.internal.MailService;
import com.alphaxine.alphavyne.platform.mail.internal.MailSmtpFixtures;
import com.alphaxine.alphavyne.platform.mail.internal.MailStore;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMailStore;
import com.alphaxine.alphavyne.pp.internal.service.MailAlertChannel;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The HR and alert seams over the one mail channel: the offer Send action, hand-offs, the alert channel; what must never be sent; the flag-off behaviour. */
class MailAdaptersTest {
    final Cfg cfg = new Cfg();
    final InMemoryMailStore store = new InMemoryMailStore();
    MailService svc;

    MailService mail(FakeSmtpServer s) {
        cfg.with("mail.reply_to.purchase_order", "desk@example.com").with("mail.reply_to.offer", "desk@example.com").with("mail.reply_to.hr_notice", "desk@example.com").with("mail.reply_to.alert", "desk@example.com").with("mail.enabled", true).with("mail.smtp.host", "127.0.0.1").with("mail.smtp.port", (long) s.port()).with("mail.smtp.tls_mode", "NONE").with("mail.internal_domains", List.of("example.com"))
           .with("mail.sender.offer", "People Team <people@example.com>").with("mail.sender.hr_notice", "HR <hr@example.com>").with("mail.sender.alert", "Alerts <alerts@example.com>");
        svc = MailSmtpFixtures.service(store, cfg);
        return svc;
    }

    /** An application at the offer stage and an approved offer, built straight into the store (the recruiting path before it is covered by HcmRecruitingScenarioTest). */
    Doc approvedOffer(HcmFix f, String email) {
        Doc cand = f.e.hcmCore.insert("CANDIDATE", "ACTIVE", null, m("name", "Candice Applicant (demo)", "email", email, "source", "REFERRAL"), "test");
        Doc req = f.e.hcmCore.insert("REQUISITION", "OPEN", "1000", m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-1", "openings", 1L, "employmentType", "PERMANENT"), "test");
        Doc app = f.e.hcmCore.insert("APPLICATION", "OFFER", null, m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-19"), "test");
        Doc offer = f.doc("OFFER", m("application", app.number(), "jobTitle", "Analyst", "annualBase", 45_000_000L, "currency", "INR", "startDate", "2026-12-15", "employmentType", "PERMANENT", "expiryDate", "2026-12-20"));
        f.act("OFFER", offer, "submit", f.e.user);
        f.act("OFFER", offer, "approve", f.e.approver);
        return f.get("OFFER", offer.number());
    }

    Doc send(HcmFix f, Doc offer) { return CurrentUser.runAs(f.e.user, () -> f.act("OFFER", offer, "send", f.e.user)); }

    @Test void withTheChannelOffTheOfferSendBehavesAsBefore() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            HcmFix f = new HcmFix();
            MailService m = mail(s);
            cfg.with("mail.enabled", false);
            f.e.hcmAdapters.add(new MailOutboundAdapter(m, cfg));
            assertFalse(f.e.hcmCore.channelLive("EMAIL"));
            Doc sent = send(f, approvedOffer(f, "candice@example.invalid"));
            assertEquals("SENT", sent.status());
            assertTrue(Data.str(sent.data(), "letter").contains("Candice Applicant (demo)"));
            assertEquals(null, Data.str(sent.data(), "emailedTo"));
            assertEquals(0, f.e.hcmCore.all("OUTBOUND").size(), "no hand-off recorded: exactly the behaviour before the channel existed");
            assertEquals(0, store.list(null, null, 10).size());
            assertEquals(0, s.commands.size());
        }
    }

    @Test void offerSendEmailsTheCandidateAFailureKeepsItApprovedAndARetryFromTheLogDoesNotDuplicate() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            HcmFix f = new HcmFix();
            MailService m = mail(s);
            f.e.hcmAdapters.add(new MailOutboundAdapter(m, cfg));
            Doc offer = approvedOffer(f, "candice@example.invalid");
            s.dataReply = 451;
            PlatformException.Conflict c = assertThrows(PlatformException.Conflict.class, () -> send(f, offer));
            assertTrue(c.getMessage().contains("stays Approved") && c.getMessage().contains("mail delivery log"), c.getMessage());
            assertEquals("APPROVED", f.get("OFFER", offer.number()).status(), "never marked sent on failure");
            MailStore.Row failed = store.list("FAILED", null, 5).get(0);
            assertEquals("OFFER", failed.docType());
            assertEquals(List.of("candice@example.invalid"), failed.to());
            assertEquals("OFFER|OFFER|" + offer.number(), failed.idempotencyKey());
            // the provider recovers; a person retries from the log, then presses Send on the offer: no second e-mail
            s.dataReply = 250;
            Principal admin = f.e.user;
            assertTrue(svc.retry(failed.id(), admin).transmitted());
            assertEquals(1, s.messages.size());
            Doc sent = send(f, f.get("OFFER", offer.number()));
            assertEquals("SENT", sent.status());
            assertEquals("candice@example.invalid", Data.str(sent.data(), "emailedTo"));
            assertEquals(1, s.messages.size(), "one e-mail in total");
            assertEquals("people@example.com", s.messages.get(0).from());
        }
    }

    @Test void offerWithoutACandidateAddressIsRefusedAndUnattendedOrBulkCandidateMailIsNeverSent() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            HcmFix f = new HcmFix();
            MailService m = mail(s);
            MailOutboundAdapter ad = new MailOutboundAdapter(m, cfg);
            f.e.hcmAdapters.add(ad);
            Doc noMail = approvedOffer(f, "x@y.test");
            f.e.hcmCore.store().update(f.e.hcmCore.store().find("CANDIDATE", Data.str(f.e.hcmCore.store().find("APPLICATION", Data.str(noMail.data(), "application")).orElseThrow().data(), "candidate")).orElseThrow().put("email", ""));
            assertThrows(PlatformException.Invalid.class, () -> send(f, noMail));
            // adapter level: bulk nurturing, other kinds, and no person signed in
            HrOutboundAdapter.Result bulk = CurrentUser.runAs(f.e.user, () -> ad.deliver(new HrOutboundAdapter.Message("EMAIL", "Hello", "body", "c@mail.test", "CANDIDATE", "CA-1")));
            assertFalse(bulk.transmitted());
            assertTrue(bulk.detail().contains("A-601"));
            assertFalse(CurrentUser.runAs(f.e.user, () -> ad.deliver(new HrOutboundAdapter.Message("EMAIL", "Hi", "b", "c@mail.test", "EMPLOYEE", "E-1"))).transmitted());
            HrOutboundAdapter.Result job = ad.deliver(new HrOutboundAdapter.Message("EMAIL", "Offer", "b", "c@mail.test", "OFFER", "OF-1"));   // no CurrentUser: an unattended job
            assertFalse(job.transmitted());
            assertTrue(job.detail().contains("no person"));
            assertFalse(ad.supports("JOB_BOARD") || ad.supports("SOCIAL"));
            assertEquals(0, s.messages.size());
            assertEquals(0, store.list(null, null, 10).size());
        }
    }

    @Test void provisioningHandOffGoesToConfiguredInternalAddressesOnlyAndOtherwiseIsOnlyRecorded() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            HcmFix f = new HcmFix();
            MailService m = mail(s);
            MailOutboundAdapter ad = new MailOutboundAdapter(m, cfg);
            f.e.hcmAdapters.add(ad);
            assertFalse(ad.supports("PROVISIONING"), "no address configured: not served, so the request stays NOT_TRANSMITTED as today");
            Doc rec = f.e.hcmCore.dispatch("PROVISIONING", "Laptop for X", "Employee E-1, start 2026-12-15", "itdesk", "ONBOARDING", "OB-1", "test");
            assertEquals("NOT_TRANSMITTED", Data.str(rec.data(), "delivery"));
            cfg.with("mail.handoff.provisioning_to", List.of("it@example.com"));
            Doc out = f.e.hcmCore.dispatch("PROVISIONING", "Laptop for X", "Employee E-1, start 2026-12-15", "itdesk", "ONBOARDING", "OB-1", "test");
            assertEquals("SENT", Data.str(out.data(), "delivery"), Data.str(out.data(), "result"));
            assertEquals("hr@example.com", s.messages.get(0).from());
            assertEquals(List.of("it@example.com"), s.messages.get(0).rcpts());
            // an external address in the list is refused by the channel itself
            cfg.with("mail.handoff.provisioning_to", List.of("it@outsider.test"));
            Doc ext = f.e.hcmCore.dispatch("PROVISIONING", "Laptop for Y", "b", "itdesk", "ONBOARDING", "OB-2", "test");
            assertEquals("NOT_TRANSMITTED", Data.str(ext.data(), "delivery"));
            assertEquals(1, s.messages.size());
            // a provider failure is recorded FAILED on the hand-off with the reason
            cfg.with("mail.handoff.provisioning_to", List.of("it@example.com"));
            s.dataReply = 451;
            Doc fail = f.e.hcmCore.dispatch("PROVISIONING", "Laptop for Z", "b", "itdesk", "ONBOARDING", "OB-3", "test");
            assertEquals("FAILED", Data.str(fail.data(), "delivery"));
            assertTrue(Data.str(fail.data(), "result").contains("451"));
        }
    }

    @Test void aRealAdapterWinsWhateverTheBeanOrder() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailService m = mail(s);
            cfg.with("mail.handoff.access_control_to", List.of("facilities@example.com"));
            for (boolean mailFirst : new boolean[] {true, false}) {
                HcmFix f = new HcmFix();
                f.e.hcmAdapters.clear();
                if (mailFirst) { f.e.hcmAdapters.add(new MailOutboundAdapter(m, cfg)); f.e.hcmAdapters.add(new LogOnlyOutboundAdapter()); }
                else { f.e.hcmAdapters.add(new LogOnlyOutboundAdapter()); f.e.hcmAdapters.add(new MailOutboundAdapter(m, cfg)); }
                Doc out = f.e.hcmCore.dispatch("ACCESS_CONTROL", "Revoke access", "b", "site access", "EMPLOYEE", "E-1", "test" + mailFirst);
                assertEquals("SENT", Data.str(out.data(), "delivery"), "mailFirst=" + mailFirst);
                Doc jb = f.e.hcmCore.dispatch("JOB_BOARD", "Posting", "b", "board", "REQUISITION", "R-1", "test");
                assertEquals("NOT_TRANSMITTED", Data.str(jb.data(), "delivery"), "job boards are never served");
            }
        }
    }

    @Test void alertChannelMailsInternalRecipientsByRoleAndRefusesWhatItShouldNot() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            MailService m = mail(s);
            MailAlertChannel ch = new MailAlertChannel(m, cfg);
            assertEquals("EMAIL", ch.name());
            cfg.with("mail.alert.recipients", "pp_planner=planner@example.com,lead@example.com;pp_supervisor=sup@outsider.test");
            assertTrue(ch.send("RAISED", "pp_planner", "AL-1", "HIGH", "Work centre overloaded", "Load 120%"));
            assertEquals(List.of("planner@example.com", "lead@example.com"), s.messages.get(0).rcpts());
            assertEquals("alerts@example.com", s.messages.get(0).from());
            assertTrue(ch.send("RAISED", "pp_planner", "AL-1", "HIGH", "Work centre overloaded", "Load 120%"), "idempotent: answered from the log");
            assertEquals(1, s.messages.size());
            assertFalse(ch.send("RAISED", "pp_supervisor", "AL-1", "HIGH", "s", "m"), "an address outside the own domains is suppressed, not sent");
            assertFalse(ch.send("RAISED", "nobody", "AL-1", "HIGH", "s", "m"), "no address for the role");
            s.dataReply = 451;
            assertThrows(IllegalStateException.class, () -> ch.send("ESCALATED", "pp_planner", "AL-2", "HIGH", "s", "m"), "a provider failure surfaces so the alert records FAILED");
            cfg.with("mail.enabled", false);
            assertFalse(ch.send("RAISED", "pp_planner", "AL-3", "HIGH", "s", "m"));
            assertEquals(1, s.messages.size());
            assertTrue(new MailConfigKeys().keys().stream().anyMatch(k -> k.key().equals("mail.enabled") && Boolean.FALSE.equals(k.defaultValue())));
        }
    }
}
