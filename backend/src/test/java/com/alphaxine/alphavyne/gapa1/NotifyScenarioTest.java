package com.alphaxine.alphavyne.gapa1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.notify.api.NotifyApi;
import com.alphaxine.alphavyne.platform.notify.api.RecipientResolver;
import com.alphaxine.alphavyne.platform.notify.internal.NotifyConfigKeys;
import com.alphaxine.alphavyne.platform.notify.internal.NotifyService;
import com.alphaxine.alphavyne.platform.notify.internal.NotifyEventSubscriber;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-116/118: templates with placeholders and languages, rules from events, in-app inbox, e-mail through the mail channel, off by default. Same scenario on PostgreSQL (PostgresGapA1Test). */
public class NotifyScenarioTest {
    static final class FakeMail implements MailApi {
        boolean on = true; String status = MailResult.SENT; final List<MailRequest> sent = new ArrayList<>();
        @Override public boolean enabled() { return on; }
        @Override public MailResult send(MailRequest r) { if (!on) return new MailResult(0, MailResult.NOT_ENABLED, "", "off", false); sent.add(r); return new MailResult(1, status, "", status.equals("SENT") ? "" : "refused", false); }
    }

    static Principal login(String name) { return new Principal("u-" + name, name, name, Set.of("notify.inbox.read"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"))); }

    static void tpl(ErpEnv e, String code, String family, String lang, String subject, String body) {
        e.refs.create("notify", "NOTIFY_TEMPLATE", new ReferenceService.Change(code, true, Map.of("name", code, "family", family, "language", lang, "subject", subject, "body", body)), e.user);
    }

    static void rule(ErpEnv e, String code, Map<String, Object> f) { e.refs.create("notify", "NOTIFY_RULE", new ReferenceService.Change(code, true, f), e.user); }

    public static void scenario(ErpEnv e) {
        var cfg = e.p.config();
        for (var k : new NotifyConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        FakeMail mail = new FakeMail();
        RecipientResolver mgr = new RecipientResolver() {
            public String relation() { return "test.manager_of_employee"; }
            public String description() { return "test"; }
            public List<Recipient> resolve(Context c) { return "E-9".equals(Data.str(c.data(), "employee")) ? List.of(new Recipient("boss", "boss@example.test", "hi")) : List.of(); }
        };
        NotifyService svc = new NotifyService(e.p.records(), cfg, mail, e.p.audit(), e.p.clock(), List.of(mgr));
        NotifyEventSubscriber sub = new NotifyEventSubscriber(svc);
        tpl(e, "LEAVE-EN", "LEAVE_SUBMITTED", "en", "Leave {{number}} to decide", "{{data.employee}} wants {{data.fromDate}} to {{data.toDate}}. Missing: [{{data.nothing}}]");
        tpl(e, "LEAVE-HI", "LEAVE_SUBMITTED", "hi", "Chhutti {{number}}", "{{data.employee}} {{data.fromDate}}");
        rule(e, "R-LEAVE", Map.of("name", "Tell the manager", "topic", "hcm.leaverequest.*", "whenField", "status", "whenValue", "SUBMITTED", "recipientType", "RELATION", "recipientValue", "test.manager_of_employee", "family", "LEAVE_SUBMITTED", "channel", "BOTH", "mailKind", "HR_NOTICE"));
        rule(e, "R-CREATOR", Map.of("name", "Tell the creator", "topic", "hcm.leaverequest.approved", "recipientType", "CREATOR", "family", "LEAVE_SUBMITTED", "channel", "IN_APP"));
        e.p.records().of("hcm").insert(new Doc(0, "LEAVEREQUEST", "LR-T1", null, "SUBMITTED", null, null, null, 0, Data.mapOf("employee", "E-9", "fromDate", "2026-12-14", "toDate", "2026-12-15"), "anna", Instant.parse("2026-12-09T05:00:00Z"), "anna", Instant.parse("2026-12-09T05:00:00Z"), 0));
        Map<String, Object> payload = Data.mapOf("number", "LR-T1", "status", "SUBMITTED", "amount", 0L);

        // 1. OFF by default: identical behaviour, nothing created, nothing mailed
        sub.handle("hcm.leaverequest.submitted", "1000", payload);
        assertEquals(0, svc.mine(login("boss"), false).size(), "notify.enabled is off");
        assertEquals(NotifyApi.Result.OFF, svc.send(new NotifyApi.Message("LEAVE_SUBMITTED", "boss", null, null, Map.of(), null, null, "k", null)));
        assertTrue(mail.sent.isEmpty());

        // 2. on, in-app only (mail flag off): the manager gets the notification in their language, placeholders filled, unknown ones empty
        cfg.values.put(NotifyConfigKeys.ENABLED, true);
        sub.handle("hcm.leaverequest.submitted", "1000", payload);
        var inbox = svc.mine(login("boss"), false);
        assertEquals(1, inbox.size());
        assertEquals("Chhutti LR-T1", inbox.get(0).subject(), "the recipient's language hi is used");
        assertEquals("UNREAD", inbox.get(0).status());
        assertTrue(mail.sent.isEmpty(), "notify.email.enabled is off");
        assertEquals("NOT_REQUESTED", inbox.get(0).emailStatus());

        // 3. at-least-once delivery: the same event again changes nothing
        sub.handle("hcm.leaverequest.submitted", "1000", payload);
        assertEquals(1, svc.mine(login("boss"), false).size());

        // 4. the condition: an event whose status differs is ignored; a rule of another topic does not fire
        sub.handle("hcm.leaverequest.submitted", "1000", Data.mapOf("number", "LR-T1", "status", "DRAFT"));
        sub.handle("hcm.timesheet.submitted", "1000", payload);
        assertEquals(1, svc.mine(login("boss"), false).size());

        // 5. e-mail through the mail channel (internal origin) when the flag is on; a refusal does not remove the in-app notice
        cfg.values.put(NotifyConfigKeys.EMAIL, true);
        e.p.records().of("hcm").insert(new Doc(0, "LEAVEREQUEST", "LR-T2", null, "SUBMITTED", null, null, null, 0, Data.mapOf("employee", "E-9", "fromDate", "2026-12-21", "toDate", "2026-12-22"), "anna", Instant.parse("2026-12-09T05:00:00Z"), "anna", Instant.parse("2026-12-09T05:00:00Z"), 0));
        sub.handle("hcm.leaverequest.submitted", "1000", Data.mapOf("number", "LR-T2", "status", "SUBMITTED"));
        assertEquals(1, mail.sent.size());
        assertEquals(MailRequest.Origin.INTERNAL_JOB, mail.sent.get(0).origin());
        assertEquals(List.of("boss@example.test"), mail.sent.get(0).to());
        assertEquals("HR_NOTICE", mail.sent.get(0).docType());
        assertEquals(2, svc.mine(login("boss"), false).size());
        assertEquals("SENT", svc.mine(login("boss"), false).get(0).emailStatus());
        mail.status = MailResult.FAILED;
        e.p.records().of("hcm").insert(new Doc(0, "LEAVEREQUEST", "LR-T3", null, "SUBMITTED", null, null, null, 0, Data.mapOf("employee", "E-9", "fromDate", "2026-12-28", "toDate", "2026-12-29"), "anna", Instant.parse("2026-12-09T05:00:00Z"), "anna", Instant.parse("2026-12-09T05:00:00Z"), 0));
        sub.handle("hcm.leaverequest.submitted", "1000", Data.mapOf("number", "LR-T3", "status", "SUBMITTED"));
        assertEquals(3, svc.mine(login("boss"), false).size(), "a refused mail leaves the in-app notice");
        assertEquals("FAILED", svc.mine(login("boss"), false).get(0).emailStatus());

        // 6. CREATOR recipient, default language fallback (no creator language: en)
        sub.handle("hcm.leaverequest.approved", "1000", Data.mapOf("number", "LR-T1", "status", "APPROVED"));
        var anna = svc.mine(login("anna"), false);
        assertEquals(1, anna.size());
        assertEquals("Leave LR-T1 to decide", anna.get(0).subject());
        assertEquals("E-9 wants 2026-12-14 to 2026-12-15. Missing: []", anna.get(0).body());

        // 7. inbox: counts, mark read, nobody reads another person's
        assertEquals(3L, svc.unread(login("boss")));
        String id = svc.mine(login("boss"), true).get(0).id();
        assertEquals(1, svc.markRead(login("boss"), id));
        assertEquals(0, svc.markRead(login("boss"), id));
        assertThrows(PlatformException.NotFound.class, () -> svc.markRead(login("anna"), id));
        assertEquals(2L, svc.unread(login("boss")));
        assertEquals(2, svc.markAllRead(login("boss")));
        assertEquals(0L, svc.unread(login("boss")));

        // 8. no template, no message; a template check reports missing placeholders
        assertFalse(svc.send(new NotifyApi.Message("NO_SUCH_FAMILY", "boss", null, null, Map.of(), null, null, "k2", null)).inApp());
        Map<String, Object> pv = svc.preview("LEAVE_SUBMITTED", "en", Map.of("number", "X1", "data", Map.of("employee", "E-1")), e.user);
        assertEquals("Leave X1 to decide", pv.get("subject"));
        assertEquals(List.of("data.fromDate", "data.nothing", "data.toDate"), pv.get("missingPlaceholders"));
    }

    @Test void templatesRulesInboxAndMail() { scenario(ErpEnv.inMemory()); }
}
