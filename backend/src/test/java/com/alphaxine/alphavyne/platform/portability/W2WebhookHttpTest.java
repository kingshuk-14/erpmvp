package com.alphaxine.alphavyne.platform.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.events.internal.HttpWebhookSender;
import com.alphaxine.alphavyne.platform.events.internal.WebhookService;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The real HTTP sender against a local fake receiver: headers and body arrive, a redirect is not followed, internal addresses are refused unless the host is listed. */
class W2WebhookHttpTest {
    @Test void postsBodyAndHeadersAndDoesNotFollowRedirects() throws Exception {
        try (FakeHttpServer srv = new FakeHttpServer(r -> r.path().equals("/moved") ? new FakeHttpServer.Resp(302, "text/plain", new byte[0]) : FakeHttpServer.Resp.ok("text/plain", "ok".getBytes()))) {
            HttpWebhookSender s = new HttpWebhookSender();
            String base = "http://127.0.0.1:" + srv.server.getAddress().getPort();
            assertEquals(200, s.post(new WebhookService.Request(base + "/hook", "{\"a\":1}", Map.of("X-AlphaVyne-Event", "t.e", "Content-Type", "application/json")), true));
            FakeHttpServer.Req q = srv.requests.get(0);
            assertEquals("POST", q.method());
            assertEquals("{\"a\":1}", new String(q.body()));
            assertEquals("t.e", q.headers().get("x-alphavyne-event"));
            assertEquals(302, s.post(new WebhookService.Request(base + "/moved", "{}", Map.of()), true), "redirect is returned, not followed");
            assertEquals(2, srv.requests.size());
            assertThrows(IllegalStateException.class, () -> s.post(new WebhookService.Request(base + "/hook", "{}", Map.of()), false), "loopback is refused when the host is not listed");
            assertTrue(srv.requests.size() == 2);
        }
    }
}
