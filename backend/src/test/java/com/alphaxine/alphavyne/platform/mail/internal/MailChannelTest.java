package com.alphaxine.alphavyne.platform.mail.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel.DocumentMail;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest.Attachment;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.mail.internal.MailStore.Row;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMailStore;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;

/** The e-mail channel against a fake SMTP server and a fake HTTP relay on the loopback interface (no external network). Nothing here proves a real provider. */
public class MailChannelTest {
    static final Principal BUYER = new Principal("u1", "buyer1", "Buyer", Set.of(), Map.of());

    public static final class Cfg implements ConfigApi {
        final Map<String, Object> set = new HashMap<>();
        final Map<String, Object> defaults = new HashMap<>();
        public Cfg() { for (ConfigKeySpec k : new MailConfigKeys().keys()) defaults.put(k.key(), k.defaultValue()); }
        public Cfg with(String k, Object v) { set.put(k, v); return this; }
        @Override public Optional<Object> value(String key, String scope) { return Optional.ofNullable(set.containsKey(key) ? set.get(key) : defaults.get(key)); }
        @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(null); }
        @Override public long number(String key, String scope) { return ((Number) value(key, scope).orElse(0L)).longValue(); }
        @Override public boolean bool(String key, String scope) { return Boolean.TRUE.equals(value(key, scope).orElse(false)); }
        @SuppressWarnings("unchecked") @Override public List<String> stringList(String key, String scope) { return (List<String>) value(key, scope).orElse(List.of()); }
    }

    static final class Env {
        final Cfg cfg = new Cfg();
        final InMemoryMailStore store = new InMemoryMailStore();
        final RecordingAudit audit = new RecordingAudit();
        final MutableClock clock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
        final Map<String, String> secrets = new HashMap<>(Map.of("env:MAIL_PW", "s3cret-pw"));
        final SecretRefs refs = ref -> Optional.ofNullable(secrets.get(ref));
        final SmtpTransport smtp = new SmtpTransport(refs);
        final HttpMailTransport http = new HttpMailTransport(refs);
        final MailService svc;

        Env(FakeSmtpServer s) {
            cfg.with("mail.reply_to.purchase_order", "desk@example.com").with("mail.reply_to.offer", "desk@example.com").with("mail.reply_to.hr_notice", "desk@example.com").with("mail.reply_to.alert", "desk@example.com").with("mail.enabled", true).with("mail.smtp.host", "127.0.0.1").with("mail.smtp.tls_mode", "NONE").with("mail.internal_domains", List.of("example.com"))
               .with("mail.sender.purchase_order", "Purchasing <purchasing@example.com>").with("mail.sender.offer", "People Team <people@example.com>")
               .with("mail.sender.hr_notice", "HR <hr@example.com>").with("mail.sender.alert", "AlphaVyne Alerts <alerts@example.com>");
            if (s != null) cfg.with("mail.smtp.port", (long) s.port());
            svc = new MailService(store, new MailLog(store), cfg, List.of(smtp, http), audit, clock);
        }
    }

    public static MailRequest po(String key) {
        return MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "Purchase order 4500000001", "Please deliver.\nThanks", "PO", "4500000001", "buyer1", null, key);
    }

    @Test void switchedOffByDefaultNothingIsSentOrLogged() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            e.cfg.with("mail.enabled", false);
            MailResult r = e.svc.send(po(""));
            assertEquals(MailResult.NOT_ENABLED, r.status());
            assertFalse(r.transmitted());
            assertEquals(0, e.store.list(null, null, 10).size());
            assertEquals(0, s.commands.size());
            assertFalse(new Env(null).svc.enabled() && !new Env(null).cfg.bool("mail.enabled", null) );
            assertFalse(new Cfg().bool("mail.enabled", null), "default is OFF");
        }
    }

    @Test void sendsThroughSmtpWithAuthPerTypeSenderAndLogsTheProviderId() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            s.user = "mailer"; s.pass = "s3cret-pw";
            Env e = new Env(s);
            e.cfg.with("mail.smtp.username", "mailer").with("mail.smtp.password_ref", "env:MAIL_PW").with("mail.reply_to.purchase_order", "purchasing-desk@example.com");
            MailResult r = e.svc.send(po("PO|PO|4500000001"));
            assertEquals(MailResult.SENT, r.status(), r.detail());
            assertTrue(r.transmitted());
            assertEquals("QID1", r.providerMessageId());
            assertEquals(1, s.messages.size());
            var m = s.messages.get(0);
            assertEquals("purchasing@example.com", m.from());
            assertEquals(List.of("sales@supplier.test"), m.rcpts());
            assertEquals("mailer", m.authUser());
            assertTrue(m.data().contains("From: Purchasing <purchasing@example.com>"), m.data());
            assertTrue(m.data().contains("Reply-To: purchasing-desk@example.com"));
            assertTrue(m.data().contains("Subject: Purchase order 4500000001"));
            String b64 = m.data().substring(m.data().indexOf("base64\r\n\r\n") + 10).replaceAll("\\s", "");
            assertEquals("Please deliver.\nThanks", new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8));
            Row row = e.store.find(r.deliveryId()).orElseThrow();
            assertEquals("SENT", row.status());
            assertEquals("SMTP", row.provider());
            assertEquals("Purchasing <purchasing@example.com>", row.sender());
            assertEquals("buyer1", row.requestedBy());
            // another kind uses its own sender identity
            MailResult o = e.svc.send(MailRequest.byPerson(MailDocTypes.OFFER, List.of("cand@mail.test"), "Offer", "Letter", "OFFER", "OF-1", "hr1", null, ""));
            assertEquals(MailResult.SENT, o.status(), o.detail());
            assertEquals("people@example.com", s.messages.get(1).from());
            assertTrue(s.messages.get(1).data().contains("From: People Team <people@example.com>"));
            // the password is not in the log, the audit or any result
            String all = e.store.list(null, null, 50).toString() + e.audit.events + r + o;
            assertFalse(all.contains("s3cret-pw"));
            assertEquals(2, e.audit.events.size());
        }
    }

    @Test void authLoginAlsoWorksAndABadPasswordFailsVisibly() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            s.user = "mailer"; s.pass = "s3cret-pw"; s.offerAuthLoginOnly = true;
            Env e = new Env(s);
            e.cfg.with("mail.smtp.username", "mailer").with("mail.smtp.password_ref", "env:MAIL_PW");
            assertEquals(MailResult.SENT, e.svc.send(po("")).status());
            e.secrets.put("env:MAIL_PW", "wrong");
            MailResult bad = e.svc.send(po(""));
            assertEquals(MailResult.FAILED, bad.status());
            assertTrue(bad.detail().contains("535"), bad.detail());
            assertFalse(bad.detail().contains("wrong"));
            assertEquals(1, s.messages.size());
        }
    }

    @Test void aLiteralPasswordIsRefusedAndTheServerIsNeverContacted() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            e.cfg.with("mail.smtp.username", "mailer").with("mail.smtp.password_ref", "hunter2");
            MailResult r = e.svc.send(po(""));
            assertEquals(MailResult.SUPPRESSED, r.status());
            assertTrue(r.detail().contains("secret reference"), r.detail());
            assertFalse(r.detail().contains("hunter2") || e.store.list(null, null, 5).toString().contains("hunter2"));
            assertEquals(0, s.commands.size());
            e.cfg.with("mail.smtp.password_ref", "env:UNSET_VAR");   // unresolvable reference: fail closed
            MailResult u = e.svc.send(po(""));
            assertEquals(MailResult.FAILED, u.status());
            assertTrue(u.detail().contains("cannot be resolved"));
            assertEquals(0, s.messages.size());
        }
    }

    @Test void authenticationOverAnUnencryptedLinkToAnotherHostIsRefused() throws Exception {
        Env e = new Env(null);
        e.cfg.with("mail.smtp.host", "mail.example.com").with("mail.smtp.username", "u").with("mail.smtp.password_ref", "env:MAIL_PW");
        MailResult r = e.svc.send(po(""));
        assertEquals(MailResult.SUPPRESSED, r.status());
        assertTrue(r.detail().contains("loopback"), r.detail());
    }

    @Test void aFailedSendIsLoggedVisibleNeverTransmittedAndRetryableOnce() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            s.dataReply = 451;
            MailResult r = e.svc.send(po("PO|PO|1"));
            assertEquals(MailResult.FAILED, r.status());
            assertFalse(r.transmitted());
            assertTrue(r.retryable());
            assertTrue(r.detail().contains("451"), r.detail());
            Row row = e.store.find(r.deliveryId()).orElseThrow();
            assertEquals("FAILED", row.status());
            assertEquals(1, row.attempts());
            assertTrue(row.bodyRetained());
            assertEquals(0, e.store.sentBetween(Instant.EPOCH, Instant.parse("2100-01-01T00:00:00Z")));
            // the provider recovers; a person retries from the log
            s.dataReply = 250;
            MailResult again = e.svc.retry(r.deliveryId(), BUYER);
            assertEquals(MailResult.SENT, again.status(), again.detail());
            Row after = e.store.find(r.deliveryId()).orElseThrow();
            assertEquals("SENT", after.status());
            assertEquals(2, after.attempts());
            assertEquals("", after.reason());
            assertEquals(1, s.messages.size());
            assertEquals(1, e.store.list(null, null, 10).size(), "a retry updates the row, it does not add one");
            assertEquals(1, e.audit.count("MAIL_RETRY"));
            assertThrows(PlatformException.Conflict.class, () -> e.svc.retry(r.deliveryId(), BUYER), "a sent message cannot be retried");
            // the document is then 'sent' again with the same idempotency key: the earlier delivery answers, nothing is sent twice
            MailResult dup = e.svc.send(po("PO|PO|1"));
            assertTrue(dup.transmitted());
            assertEquals(r.deliveryId(), dup.deliveryId());
            assertEquals(1, s.messages.size());
        }
    }

    @Test void twoPeopleRetryingTheSameFailureSendItOnce() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            s.dataReply = 451;
            MailResult r = e.svc.send(po(""));
            s.dataReply = 250;
            Row stale = e.store.find(r.deliveryId()).orElseThrow();
            assertTrue(e.store.claimRetry(stale.id(), stale.attempts(), Instant.now()), "first claim wins");
            assertFalse(e.store.claimRetry(stale.id(), stale.attempts(), Instant.now()), "second claim with the same attempt count loses");
        }
    }

    @Test void unreachableServerFailsAndRefusedRecipientsSendNothing() throws Exception {
        Env dead = new Env(null);
        dead.cfg.with("mail.smtp.port", 1L);
        MailResult r = dead.svc.send(po(""));
        assertEquals(MailResult.FAILED, r.status());
        assertTrue(r.retryable());
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            s.rejectRcpt = a -> a.startsWith("bad");
            MailResult x = e.svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("ok@supplier.test", "bad@supplier.test"), "PO", "x", "PO", "1", "buyer1", null, ""));
            assertEquals(MailResult.FAILED, x.status());
            assertTrue(x.detail().contains("nothing was sent"), x.detail());
            assertEquals(0, s.messages.size(), "no half-sent message");
        }
    }

    @Test void kindWithoutSenderIdentityIsRefusedAndRetryableAfterConfiguration() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            e.cfg.with("mail.sender.purchase_order", "");
            MailResult r = e.svc.send(po(""));
            assertEquals(MailResult.SUPPRESSED, r.status());
            assertTrue(r.detail().contains("mail.sender.purchase_order"), r.detail());
            assertTrue(r.retryable());
            assertEquals(0, s.commands.size());
            e.cfg.with("mail.sender.purchase_order", "Purchasing <purchasing@example.com>");
            assertEquals(MailResult.SENT, e.svc.retry(r.deliveryId(), BUYER).status());
        }
    }

    @Test void dailyCapIsEnforcedAndLiftsTheNextDay() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            e.cfg.with("mail.daily_cap", 2L);
            assertEquals(MailResult.SENT, e.svc.send(po("")).status());
            assertEquals(MailResult.SENT, e.svc.send(po("")).status());
            MailResult third = e.svc.send(po(""));
            assertEquals(MailResult.SUPPRESSED, third.status());
            assertTrue(third.detail().contains("daily cap"));
            assertEquals(2, s.messages.size());
            e.clock.advance(Duration.ofHours(15));   // next UTC day
            assertEquals(MailResult.SENT, e.svc.retry(third.deliveryId(), BUYER).status());
            assertEquals(3, s.messages.size());
            e.cfg.with("mail.daily_cap", 0L);        // a cap of zero sends nothing (fail closed)
            assertEquals(MailResult.SUPPRESSED, e.svc.send(po("")).status());
        }
    }

    @Test void unattendedMailGoesOnlyToOwnDomainsAndNeverWithAnAttachment() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            MailResult ext = e.svc.send(MailRequest.internal(MailDocTypes.ALERT, List.of("boss@supplier.test"), "Alert", "x", "ALERT", "AL-1", ""));
            assertEquals(MailResult.SUPPRESSED, ext.status());
            assertFalse(ext.retryable(), "a policy refusal is not retryable");
            assertEquals(0, s.commands.size());
            MailResult in = e.svc.send(MailRequest.internal(MailDocTypes.ALERT, List.of("ops@example.com"), "Alert", "x", "ALERT", "AL-1", "ALERT|AL-1"));
            assertEquals(MailResult.SENT, in.status(), in.detail());
            e.cfg.with("mail.internal_domains", List.of());
            assertEquals(MailResult.SUPPRESSED, e.svc.send(MailRequest.internal(MailDocTypes.ALERT, List.of("ops@example.com"), "Alert", "x", "ALERT", "AL-2", "")).status());
            assertThrows(PlatformException.Conflict.class, () -> e.svc.retry(ext.deliveryId(), BUYER));
            // a "person" without a name is not a person pressing send
            assertEquals(MailResult.SUPPRESSED, e.svc.send(MailRequest.byPerson(MailDocTypes.OFFER, List.of("c@mail.test"), "Offer", "x", "OFFER", "OF-9", "system", null, "")).status());
            assertThrows(PlatformException.Forbidden.class, () -> e.svc.send(new DocumentMail(MailDocTypes.PURCHASE_ORDER, List.of("a@b.test"), "s", "b", "PO", "1", null, null, null, false), null));
        }
    }

    @Test void recipientAndSubjectInjectionIsRefusedOrNeutralised() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            MailResult r = e.svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("a@supplier.test\r\nBcc: spy@evil.test"), "PO", "x", "PO", "1", "buyer1", null, ""));
            assertEquals(MailResult.SUPPRESSED, r.status());
            assertEquals(0, s.commands.size());
            MailResult ok = e.svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("a@supplier.test"), "PO 1\r\nBcc: spy@evil.test", "x", "PO", "1", "buyer1", null, ""));
            assertEquals(MailResult.SENT, ok.status(), ok.detail());
            String data = s.messages.get(0).data();
            assertFalse(data.contains("\r\nBcc:"), data);
            assertTrue(data.contains("Subject: PO 1 Bcc: spy@evil.test"));
            assertEquals(MailResult.SUPPRESSED, e.svc.send(MailRequest.byPerson("NOT_A_KIND", List.of("a@supplier.test"), "s", "b", "", "", "buyer1", null, "")).status());
            assertEquals(MailResult.SUPPRESSED, e.svc.send(MailRequest.byPerson(MailDocTypes.OFFER, List.of(), "s", "b", "", "", "hr1", null, "")).status());
        }
    }

    @Test void attachmentTravelsAsMultipartAndIsCappedInSize() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            byte[] pdf = "%PDF-1.4 fake".getBytes(StandardCharsets.US_ASCII);
            MailResult r = e.svc.send(new DocumentMail(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "PO", "see attached", "PO", "1", "po 1.pdf", "application/pdf", pdf, false), BUYER);
            assertEquals(MailResult.SENT, r.status(), r.detail());
            String d = s.messages.get(0).data();
            assertTrue(d.contains("multipart/mixed"));
            assertTrue(d.contains("filename=\"po_1.pdf\""), d);
            assertTrue(d.replaceAll("\\s", "").contains(Base64.getEncoder().encodeToString(pdf)));
            e.cfg.with("mail.max_attachment_bytes", 5L);
            assertEquals(MailResult.SUPPRESSED, e.svc.send(new DocumentMail(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "PO", "b", "PO", "2", "x.pdf", "application/pdf", pdf, false), BUYER).status());
            // a deliberate second dispatch of the same document needs resend=true
            e.cfg.with("mail.max_attachment_bytes", 5242880L);
            DocumentMail again = new DocumentMail(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "PO", "see attached", "PO", "1", "po1.pdf", "application/pdf", pdf, false);
            assertEquals(r.deliveryId(), e.svc.send(again, BUYER).deliveryId());
            assertEquals(1, s.messages.size());
            MailResult second = e.svc.send(new DocumentMail(again.docType(), again.to(), again.subject(), again.body(), again.relatedKind(), again.relatedNumber(), again.fileName(), again.contentType(), again.content(), true), BUYER);
            assertEquals(MailResult.SENT, second.status());
            assertEquals(2, s.messages.size());
        }
    }

    @Test void bodiesAreKeptOnlyForTheRetentionPeriodAndALateRetryIsRefused() throws Exception {
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            Env e = new Env(s);
            s.dataReply = 451;
            MailResult r = e.svc.send(po(""));
            assertTrue(e.store.find(r.deliveryId()).orElseThrow().bodyRetained());
            e.clock.advance(Duration.ofDays(31));
            assertTrue(e.svc.purge() >= 1);
            Row row = e.store.find(r.deliveryId()).orElseThrow();
            assertFalse(row.bodyRetained());
            assertNotNull(row.bodyPurgedAt());
            assertEquals("Purchase order 4500000001", row.subject(), "metadata stays");
            assertThrows(PlatformException.Conflict.class, () -> e.svc.retry(r.deliveryId(), BUYER));
            e.cfg.with("mail.body_retention_days", 0L);   // 0 = never stored
            s.dataReply = 250;
            MailResult n = e.svc.send(po(""));
            assertFalse(e.store.find(n.deliveryId()).orElseThrow().bodyRetained());
        }
    }

    @Test void startTlsWithAnUntrustedCertificateIsRefusedAndWithATrustedOneWorks() throws Exception {
        File ks = File.createTempFile("av-mail", ".p12");
        ks.delete();
        Process p = new ProcessBuilder("keytool", "-genkeypair", "-alias", "t", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", ks.getPath(), "-storepass", "changeit").redirectErrorStream(true).start();
        assertEquals(0, p.waitFor(), new String(p.getInputStream().readAllBytes()));
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(ks.toPath())) { store.load(in, "changeit".toCharArray()); }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store, "changeit".toCharArray());
        SSLContext serverCtx = SSLContext.getInstance("TLS");
        serverCtx.init(kmf.getKeyManagers(), null, null);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(store);
        SSLContext clientCtx = SSLContext.getInstance("TLS");
        clientCtx.init(null, tmf.getTrustManagers(), null);
        try (FakeSmtpServer s = new FakeSmtpServer()) {
            s.tls = serverCtx; s.user = "mailer"; s.pass = "s3cret-pw";
            Env e = new Env(s);
            e.cfg.with("mail.smtp.host", "localhost").with("mail.smtp.tls_mode", "STARTTLS").with("mail.smtp.username", "mailer").with("mail.smtp.password_ref", "env:MAIL_PW");
            MailResult untrusted = e.svc.send(po(""));   // default trust store does not know the self-signed certificate
            assertEquals(MailResult.FAILED, untrusted.status());
            assertEquals(0, s.messages.size());
            MailResult.class.getName();
            Env t = new Env(s);
            t.cfg.with("mail.smtp.host", "localhost").with("mail.smtp.tls_mode", "STARTTLS").with("mail.smtp.username", "mailer").with("mail.smtp.password_ref", "env:MAIL_PW");
            MailService svc = new MailService(t.store, new MailLog(t.store), t.cfg, List.of(new SmtpTransport(t.refs).withTls(clientCtx::getSocketFactory)), t.audit, t.clock);
            MailResult ok = svc.send(po(""));
            assertEquals(MailResult.SENT, ok.status(), ok.detail());
            assertTrue(s.tlsEstablished);
            assertEquals(1, s.messages.size());
            // the server stops offering STARTTLS: refuse to send in the clear
            s.tls = null;
            MailResult plain = svc.send(po(""));
            assertEquals(MailResult.FAILED, plain.status());
            assertTrue(plain.detail().contains("STARTTLS"), plain.detail());
            assertEquals(1, s.messages.size());
        } finally { ks.delete(); }
    }

    @Test void httpRelayTransportPostsJsonWithABearerTokenFromTheReference() throws Exception {
        var received = new java.util.concurrent.CopyOnWriteArrayList<String>();
        int[] status = {200};
        var srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", x -> {
            received.add(x.getRequestHeaders().getFirst("Authorization") + "\n" + new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = "{\"MessageId\":\"relay-42\"}".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status[0], out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        srv.start();
        try {
            Env e = new Env(null);
            e.secrets.put("env:RELAY_TOKEN", "tok-123");
            e.cfg.with("mail.transport", "HTTP").with("mail.http.endpoint", "http://127.0.0.1:" + srv.getAddress().getPort() + "/send").with("mail.http.token_ref", "env:RELAY_TOKEN");
            MailResult r = e.svc.send(po(""));
            assertEquals(MailResult.SENT, r.status(), r.detail());
            assertEquals("relay-42", r.providerMessageId());
            assertEquals("HTTP", e.store.find(r.deliveryId()).orElseThrow().provider());
            assertTrue(received.get(0).startsWith("Bearer tok-123\n"));
            assertTrue(received.get(0).contains("\"to\":[\"sales@supplier.test\"]") && received.get(0).contains("\"from\":\"purchasing@example.com\""), received.get(0));
            status[0] = 503;
            MailResult f = e.svc.send(po(""));
            assertEquals(MailResult.FAILED, f.status());
            assertTrue(f.detail().contains("503"));
            e.cfg.with("mail.http.endpoint", "http://relay.example.com/send");   // plain http to a non-loopback host
            assertEquals(MailResult.SUPPRESSED, e.svc.send(po("")).status());
            e.cfg.with("mail.transport", "CARRIER_PIGEON");
            assertEquals(MailResult.SUPPRESSED, e.svc.send(po("")).status());
        } finally { srv.stop(0); }
    }

    @Test void statusReportsConfigurationProblemsWithoutSecrets() throws Exception {
        Env e = new Env(null);
        e.cfg.with("mail.smtp.host", "").with("mail.sender.alert", "");
        @SuppressWarnings("unchecked") List<String> problems = (List<String>) e.svc.status().get("problems");
        assertTrue(problems.stream().anyMatch(p -> p.contains("mail.smtp.host")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("ALERT")), problems.toString());
        e.cfg.with("mail.enabled", false);
        assertEquals(List.of(), e.svc.status().get("problems"));
    }
}
