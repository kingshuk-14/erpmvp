package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.MailPoTransmission;
import com.alphaxine.alphavyne.mm.internal.service.NoopPoTransmission;
import com.alphaxine.alphavyne.mm.internal.service.PoPdfService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.mail.internal.FakeSmtpServer;
import com.alphaxine.alphavyne.platform.mail.internal.MailChannelTest.Cfg;
import com.alphaxine.alphavyne.platform.mail.internal.MailService;
import com.alphaxine.alphavyne.platform.mail.internal.MailSmtpFixtures;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMailStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-09 send over the WP-08 channel: PoTransmission is backed by DocumentMailChannel; the order is marked only when the provider accepted the message. */
class Wave8PoMailTest {
    final SalesExtFixture f = new SalesExtFixture();
    final Cfg cfg = new Cfg();
    final InMemoryMailStore store = new InMemoryMailStore();
    final String vendor = f.e.p.md().createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Bharat Components Pvt Ltd", "19AAPFU0939F1ZV", "IN", "orders@bharat.example", null, "Howrah", "12 Foundry Road", List.of("VENDOR"), null, null), "test").number();

    private PoPdfService wire(FakeSmtpServer s, boolean enabled) { return wire(s, enabled, false); }

    private PoPdfService wire(FakeSmtpServer s, boolean enabled, boolean mailFirst) {
        var c = f.e.p.config();
        c.values.put(MmPoPdfConfigKeys.ENABLED, true);
        c.values.put(MmPoPdfConfigKeys.NAME, "Alphaxine Demo Pvt Ltd");
        c.values.put(MmPoPdfConfigKeys.ADDRESS, "Unit 3A, Imagine Tech Park\nKolkata 700091");
        c.values.put(MmPoPdfConfigKeys.GSTIN, "19AAPFU0939F1ZV");
        cfg.with("mail.reply_to.purchase_order", "desk@example.com").with("mail.reply_to.offer", "desk@example.com").with("mail.reply_to.hr_notice", "desk@example.com").with("mail.reply_to.alert", "desk@example.com").with("mail.enabled", enabled).with("mail.smtp.host", "127.0.0.1").with("mail.smtp.port", (long) s.port()).with("mail.smtp.tls_mode", "NONE")
           .with("mail.internal_domains", List.of("example.com")).with("mail.sender.purchase_order", "Purchasing <purchasing@example.com>");
        MailService mail = MailSmtpFixtures.service(store, cfg);
        return new PoPdfService(f.e.p.records(), f.e.p.md(), f.e.p.config(), f.e.p.audit(), f.e.p.clock(),
                mailFirst ? List.of(new MailPoTransmission(mail, mail), new NoopPoTransmission()) : List.of(new NoopPoTransmission(), new MailPoTransmission(mail, mail)));
    }

    private Doc released() {
        Doc d = f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA", "unitPrice", 5_000L, "deliveryDate", "2026-12-15")));
        return f.e.engine.transition("mm", MmDocTypes.PO, d.number(), "release", Map.of(), f.e.approver);
    }

    private Doc reload(Doc r) { return f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow(); }

    @Test void withTheChannelOffNothingIsSentAndTheOrderIsNotMarked() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            PoPdfService pdf = wire(s, false);
            Doc r = released();
            PoPdfService.SendResult res = CurrentUser.runAs(f.e.user, () -> pdf.send(r, "buyer"));
            assertFalse(res.sent());
            assertNull(reload(r).data().get("transmittedAt"));
            assertEquals(0, s.commands.size());
            assertEquals(0, store.list(null, null, 10).size());
        }
    }

    @Test void withTheChannelOffAndTheMailAdapterListedFirstTheAnswerIsStillHonest() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            PoPdfService pdf = wire(s, false, true);   // bean order is undefined in Spring: the adapter may come first
            Doc r = released();
            PoPdfService.SendResult res = pdf.send(r, "buyer");   // no signed-in caller needed: nothing is attempted
            assertFalse(res.sent());
            assertTrue(res.detail().contains("nothing was sent"), res.detail());
            assertNull(reload(r).data().get("transmittedAt"));
            assertEquals(0, s.commands.size());
        }
    }

    @Test void withTheChannelOnTheVendorGetsThePdfAndTheOrderRecordsTheTransmission() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            PoPdfService pdf = wire(s, true);
            Doc r = released();
            PoPdfService.SendResult res = CurrentUser.runAs(f.e.user, () -> pdf.send(r, "buyer"));
            assertTrue(res.sent(), res.detail());
            assertEquals(1, s.messages.size());
            assertEquals(List.of("orders@bharat.example"), s.messages.get(0).rcpts().stream().map(x -> x.replaceAll("[<>]", "")).toList());
            assertTrue(s.messages.get(0).data().contains("purchase-order-" + r.number() + ".pdf"));
            Doc after = reload(r);
            assertEquals("orders@bharat.example", after.data().get("transmittedTo"));
            assertNotNull(after.data().get("transmittedAt"));
            assertEquals(1, store.list("SENT", null, 10).size());
        }
    }

    @Test void aProviderFailureLeavesTheOrderUnmarkedAndTheFailureInTheLog() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            PoPdfService pdf = wire(s, true);
            s.dataReply = 451;
            Doc r = released();
            PoPdfService.SendResult res = CurrentUser.runAs(f.e.user, () -> pdf.send(r, "buyer"));
            assertFalse(res.sent());
            assertNull(reload(r).data().get("transmittedAt"));
            assertEquals(1, store.list("FAILED", null, 10).size());
        }
    }

    @Test void thereIsNoUnattendedSend() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            PoPdfService pdf = wire(s, true);
            Doc r = released();
            assertThrows(PlatformException.Unauthorized.class, () -> pdf.send(r, "buyer"), "no signed-in person: nothing leaves");
            assertEquals(0, s.messages.size());
        }
    }
}
