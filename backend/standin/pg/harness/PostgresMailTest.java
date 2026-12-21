package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest.Attachment;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.mail.internal.FakeSmtpServer;
import com.alphaxine.alphavyne.platform.mail.internal.MailChannelTest.Cfg;
import com.alphaxine.alphavyne.platform.mail.internal.MailService;
import com.alphaxine.alphavyne.platform.mail.internal.MailSmtpFixtures;
import com.alphaxine.alphavyne.platform.mail.internal.MailStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The mail delivery log with the REAL JdbcMailStore on a REAL PostgreSQL (through the psql bridge): every status value against the CHECK constraints, retry, claim, purge, attachment round trip. */
class PostgresMailTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    @Test void mailLogWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try (FakeSmtpServer smtp = new FakeSmtpServer()) { scenario(smtp); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " mail-log checks against real PostgreSQL");
    }

    void scenario(FakeSmtpServer smtp) throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        MailStore store = PostgresP2PTest.<MailStore>make("com.alphaxine.alphavyne.platform.mail.internal.JdbcMailStore", jdbc);
        Cfg cfg = new Cfg();
        cfg.with("mail.reply_to.purchase_order", "desk@example.com").with("mail.reply_to.offer", "desk@example.com").with("mail.reply_to.hr_notice", "desk@example.com").with("mail.reply_to.alert", "desk@example.com").with("mail.enabled", true).with("mail.smtp.host", "127.0.0.1").with("mail.smtp.port", (long) smtp.port()).with("mail.smtp.tls_mode", "NONE").with("mail.internal_domains", List.of("example.com"))
           .with("mail.sender.purchase_order", "Purchasing <purchasing@example.com>").with("mail.sender.alert", "Alerts <alerts@example.com>");
        MailService svc = MailSmtpFixtures.service(store, cfg);
        Principal buyer = new Principal("u1", "buyer1", "Buyer", Set.of(), Map.of());
        byte[] pdf = new byte[300];
        for (int i = 0; i < pdf.length; i++) pdf[i] = (byte) (i * 7);   // binary, not text
        long[] ids = new long[4];

        step("SENT row is written with the provider id, sender, body and a binary attachment", () -> {
            MailResult r = svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test", "ops@supplier.test"), "PO 1 with 'quotes'", "Body line 1\nLine 2 ₹", "PO", "4500000001", "buyer1", new Attachment("po1.pdf", "application/pdf", pdf), "PO|PO|4500000001"));
            assertEquals("SENT", r.status(), r.detail());
            ids[0] = r.deliveryId();
            MailStore.Row row = store.find(ids[0]).orElseThrow();
            assertEquals("QID1", row.providerMessageId());
            assertEquals("SMTP", row.provider());
            assertEquals(List.of("sales@supplier.test", "ops@supplier.test"), row.to());
            assertEquals("PO 1 with 'quotes'", row.subject());
            assertEquals("Body line 1\nLine 2 ₹", row.body());
            assertEquals(pdf.length, row.attachment().length);
            assertTrue(java.util.Arrays.equals(pdf, row.attachment()), "attachment round trip");
            assertEquals("PERSON", row.origin());
        });
        step("FAILED row (4xx) and SUPPRESSED rows (policy and cap-like refusals) satisfy the CHECK constraints", () -> {
            smtp.dataReply = 451;
            MailResult f = svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "PO 2", "b", "PO", "2", "buyer1", null, ""));
            assertEquals("FAILED", f.status());
            ids[1] = f.deliveryId();
            MailResult s1 = svc.send(MailRequest.internal(MailDocTypes.ALERT, List.of("boss@outsider.test"), "Alert", "b", "ALERT", "AL-1", ""));
            assertEquals("SUPPRESSED", s1.status());
            assertFalse(s1.retryable());
            MailResult s2 = svc.send(MailRequest.byPerson("NOT_A_KIND", List.of("a@b.test"), "s", "b", "", "", "buyer1", null, ""));
            assertEquals("SUPPRESSED", s2.status());
            assertEquals("UNKNOWN", store.find(s2.deliveryId()).orElseThrow().docType());
            ids[2] = s1.deliveryId();
            assertEquals(List.of("FAILED"), store.list("FAILED", null, 10).stream().map(MailStore.Row::status).toList());
            assertEquals(2, store.list("SUPPRESSED", null, 10).size());
            assertEquals(1, store.list(null, MailDocTypes.ALERT, 10).size());
            assertEquals(4, store.list(null, null, 10).size());
        });
        step("retry claims the row once (compare and set), updates it in place and counts the attempt", () -> {
            smtp.dataReply = 250;
            MailStore.Row before = store.find(ids[1]).orElseThrow();
            assertEquals(1, before.attempts());
            assertTrue(store.claimRetry(before.id(), before.attempts(), Instant.parse("2026-12-08T11:00:00Z")));
            assertFalse(store.claimRetry(before.id(), before.attempts(), Instant.parse("2026-12-08T11:00:01Z")), "a second claim with the stale attempt count loses");
            assertFalse(store.claimRetry(ids[0], 1, Instant.now()), "a SENT row cannot be claimed");
            // the service path on a fresh failure
            smtp.dataReply = 451;
            MailResult f = svc.send(MailRequest.byPerson(MailDocTypes.PURCHASE_ORDER, List.of("sales@supplier.test"), "PO 3", "b", "PO", "3", "buyer1", null, ""));
            smtp.dataReply = 250;
            MailResult again = svc.retry(f.deliveryId(), buyer);
            assertEquals("SENT", again.status(), again.detail());
            MailStore.Row after = store.find(f.deliveryId()).orElseThrow();
            assertEquals("SENT", after.status());
            assertEquals(2, after.attempts());
            assertEquals("", after.reason());
            ids[3] = f.deliveryId();
        });
        step("idempotency key finds the SENT delivery; the day count sees only SENT", () -> {
            assertEquals(ids[0], store.sentByKey("PO|PO|4500000001").orElseThrow().id());
            assertTrue(store.sentByKey("nothing").isEmpty());
            assertTrue(store.sentByKey("").isEmpty());
            long sent = store.sentBetween(Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2100-01-01T00:00:00Z"));
            assertEquals(2, sent);
            assertEquals(0, store.sentBetween(Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2001-01-01T00:00:00Z")));
        });
        step("retention clears body and attachment, keeps the metadata, stamps the purge time", () -> {
            int n = store.purgeBodies(Instant.parse("2100-01-01T00:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"));
            assertTrue(n >= 4, "purged " + n);
            MailStore.Row row = store.find(ids[0]).orElseThrow();
            assertEquals(null, row.body());
            assertEquals(null, row.attachment());
            assertFalse(row.bodyRetained());
            assertEquals(Instant.parse("2026-12-08T12:00:00Z"), row.bodyPurgedAt());
            assertEquals("PO 1 with 'quotes'", row.subject());
            assertEquals(0, store.purgeBodies(Instant.parse("2100-01-01T00:00:00Z"), Instant.now()), "nothing left to purge");
        });
        step("the database refuses a status or document type outside the model", () -> {
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO mail.delivery (doc_type, recipients, status, origin, created_at, last_attempt_at) VALUES ('ALERT', 'a@b.test', 'PENDING', 'PERSON', now(), now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO mail.delivery (doc_type, recipients, status, origin, created_at, last_attempt_at) VALUES ('alert', 'a@b.test', 'SENT', 'PERSON', now(), now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO mail.delivery (doc_type, recipients, status, origin, created_at, last_attempt_at) VALUES ('ALERT', 'a@b.test', 'SENT', 'ROBOT', now(), now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO mail.delivery (doc_type, recipients, status, origin, created_at, last_attempt_at, attempts) VALUES ('ALERT', 'a@b.test', 'SENT', 'PERSON', now(), now(), 0)"));
        });
    }
}
