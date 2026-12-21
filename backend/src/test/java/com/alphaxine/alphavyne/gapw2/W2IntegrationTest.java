package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.events.api.EventContext;
import com.alphaxine.alphavyne.platform.events.api.InboundHandler;
import com.alphaxine.alphavyne.platform.events.internal.InboundService;
import com.alphaxine.alphavyne.platform.events.internal.WebhookService;
import com.alphaxine.alphavyne.platform.events.internal.WebhookSender;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-111 (webhooks) and PLATFORM-112 (inbound messages). */
class W2IntegrationTest {
    final InMemoryRecordStores records = new InMemoryRecordStores();
    final MapConfig cfg = new MapConfig();
    final RecordingAudit audit = new RecordingAudit();
    final TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z"));
    final List<WebhookService.Request> sent = new ArrayList<>();
    int answer = 200;
    final WebhookSender sender = (r, listed) -> { sent.add(r); if (answer < 0) throw new IllegalStateException("could not reach the receiver"); return answer; };
    final WebhookService hooks = new WebhookService(records, cfg, audit, clock, ref -> ref.equals("env:HOOK_SECRET") ? Optional.of("0123456789abcdef-secret") : Optional.empty(), sender);
    final Principal admin = TestEnv.principal("admin", Set.of(), Map.of());

    void enable() {
        cfg.put(WebhookService.ENABLED, true).put(WebhookService.HOSTS, List.of("erp.partner.example")).put(WebhookService.TOPICS, List.of("mm.po.*", "sd.*")).put(WebhookService.MAX_ATTEMPTS, 8L);
    }

    @Test void offByDefaultAndNothingIsQueued() {
        assertThrows(PlatformException.Conflict.class, () -> hooks.subscribe("ERP", "x", "https://erp.partner.example/h", List.of("mm.po.created"), "env:HOOK_SECRET", null, admin));
        assertFalse(hooks.accepts("mm.po.created"));
    }

    @Test void subscriptionRulesAreStrict() {
        enable();
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "http://erp.partner.example/h", List.of("mm.po.created"), "env:HOOK_SECRET", null, admin));
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://evil.example/h", List.of("mm.po.created"), "env:HOOK_SECRET", null, admin));
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://u:p@erp.partner.example/h", List.of("mm.po.created"), "env:HOOK_SECRET", null, admin));
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://erp.partner.example/h", List.of("hcm.employee.created"), "env:HOOK_SECRET", null, admin), "topic may not leave");
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://erp.partner.example/h", List.of("*"), "env:HOOK_SECRET", null, admin), "wider than the allow-list");
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://erp.partner.example/h", List.of("mm.po.created"), "literal-secret-value", null, admin), "no literal secret");
        assertThrows(PlatformException.Invalid.class, () -> hooks.subscribe("ERP", "x", "https://erp.partner.example/h", List.of("mm.po.created"), "env:MISSING", null, admin));
        hooks.subscribe("ERP", "ERP sync", "https://erp.partner.example/h", List.of("mm.po.*"), "env:HOOK_SECRET", null, admin);
        assertEquals(1, hooks.subscriptions().size());
        assertFalse(hooks.subscriptions().toString().contains("0123456789"), "the secret never shows");
    }

    @Test void matchingEventsAreSignedSentRetriedAndParked() {
        enable();
        cfg.put(WebhookService.MAX_ATTEMPTS, 3L);
        hooks.subscribe("ERP", "ERP sync", "https://erp.partner.example/h", List.of("mm.po.*"), "env:HOOK_SECRET", "1000", admin);
        assertTrue(hooks.accepts("mm.po.created") && !hooks.accepts("fi.journal.posted"));
        EventContext.set("evt-1");
        hooks.handle("mm.po.created", "1000", Map.of("po", "4500001"));
        hooks.handle("mm.po.created", "1000", Map.of("po", "4500001"));            // at-least-once: same event, one delivery
        hooks.handle("mm.po.created", "2000", Map.of("po", "x"));                  // other company: not for this subscription
        EventContext.set(null);
        assertEquals(1, hooks.deliveries(null, null, 10).size());
        WebhookService.Run r = hooks.deliverDue(10);
        assertEquals(1, r.sent());
        WebhookService.Request q = sent.get(0);
        String sig = q.headers().get("X-AlphaVyne-Signature");
        long ts = Long.parseLong(sig.substring(2, sig.indexOf(',')));
        assertEquals(sig.substring(sig.indexOf("v1=") + 3), WebhookService.sign("0123456789abcdef-secret", ts, q.body()));
        assertTrue(q.body().contains("\"topic\":\"mm.po.created\"") && q.headers().get("X-AlphaVyne-Delivery").endsWith("~evt-1"));
        // failure -> back-off -> dead
        EventContext.set("evt-2");
        hooks.handle("mm.po.changed", "1000", Map.of());
        EventContext.set(null);
        answer = 500;
        assertEquals(1, hooks.deliverDue(10).failed());
        assertEquals(0, hooks.deliverDue(10).failed(), "waits for its next time");
        clock.advance(Duration.ofMinutes(10));
        assertEquals(1, hooks.deliverDue(10).failed());
        clock.advance(Duration.ofMinutes(10));
        assertEquals(1, hooks.deliverDue(10).dead());
        String dead = hooks.deliveries("DEAD", null, 10).get(0).get("id").toString();
        answer = 200;
        hooks.requeue(dead, admin);
        assertEquals(1, hooks.deliverDue(10).sent());
        cfg.put(WebhookService.ENABLED, false);
        assertEquals(0, hooks.deliverDue(10).sent());
    }

    @Test void anUnreachableReceiverCountsAsAFailureAndTheAllowListIsRecheckedAtSendTime() {
        enable();
        hooks.subscribe("ERP", "ERP sync", "https://erp.partner.example/h", List.of("sd.*"), "env:HOOK_SECRET", null, admin);
        hooks.handle("sd.order.created", null, Map.of());
        answer = -1;
        assertEquals(1, hooks.deliverDue(10).failed());
        cfg.put(WebhookService.HOSTS, List.of("other.example"));
        clock.advance(Duration.ofMinutes(10));
        answer = 200;
        assertEquals(1, hooks.deliverDue(10).failed(), "host removed from the allow-list: nothing is sent");
        assertEquals(1, sent.size());
    }

    // ---- inbound -------------------------------------------------------------------------------------------------------------

    final List<String> handled = new ArrayList<>();
    final List<String> published = new ArrayList<>();
    final InboundHandler orders = new InboundHandler() {
        @Override public String channel() { return "orders"; }
        @Override public void process(String id, String company, Map<String, Object> payload) { if (payload.containsKey("bad")) throw new IllegalArgumentException("unknown customer"); handled.add(id); }
    };
    final InboundService inbound = new InboundService(records, cfg, audit, clock, List.of(orders), (t, c, p) -> published.add(t));
    final Principal partner = TestEnv.principal("svc:erp", Set.of(), Map.of());

    @Test void inboundMessagesAreStoredDedupedProcessedAndReprocessable() {
        assertThrows(PlatformException.Conflict.class, () -> inbound.receive("orders", "m1", null, Map.of(), partner));
        cfg.put(InboundService.ENABLED, true).put(InboundService.CHANNELS, List.of("orders", "stock"));
        assertThrows(PlatformException.NotFound.class, () -> inbound.receive("other", "m1", null, Map.of(), partner));
        assertThrows(PlatformException.Invalid.class, () -> inbound.receive("orders", "bad id!", null, Map.of(), partner));
        InboundService.Receipt r = inbound.receive("orders", "m1", "1000", Map.of("n", 1), partner);
        assertEquals("RECEIVED", r.status());
        assertEquals("PROCESSED", inbound.process(r.id(), partner).get("status"));
        assertTrue(inbound.receive("orders", "m1", "1000", Map.of("n", 1), partner).duplicate(), "same id: not processed twice");
        assertEquals(List.of("m1"), handled);
        // failing message is kept and can be reprocessed (the handler would be fixed meanwhile) or set aside
        InboundService.Receipt b = inbound.receive("orders", "m2", null, Map.of("bad", true), partner);
        Map<String, Object> res = inbound.process(b.id(), partner);
        assertEquals("ERROR", res.get("status"));
        assertEquals("unknown customer", res.get("error"));
        assertEquals(1, inbound.list("ERROR", null).size());
        assertEquals("ERROR", inbound.process(b.id(), partner).get("status"));
        assertEquals(2L, inbound.list("ERROR", null).get(0).get("attempts"));
        inbound.setAside(b.id(), "partner will resend", partner);
        assertEquals(0, inbound.list("ERROR", null).size());
        assertThrows(PlatformException.Conflict.class, () -> inbound.process(b.id(), partner));
        // a channel without a handler publishes an event
        InboundService.Receipt s = inbound.receive("stock", "s1", null, Map.of("sku", "A"), partner);
        inbound.process(s.id(), partner);
        assertEquals(List.of("inbound.stock"), published);
    }
}
