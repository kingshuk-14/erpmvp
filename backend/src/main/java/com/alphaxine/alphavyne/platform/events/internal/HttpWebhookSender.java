package com.alphaxine.alphavyne.platform.events.internal;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** The real sender: java.net.http, 10 s timeout, never follows redirects (a redirect could leave the allow-list), refuses addresses inside the network unless the host is allow-listed. */
@Component
public class HttpWebhookSender implements WebhookSender {
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build();

    static boolean internal(InetAddress a) { return a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress(); }

    @Override
    public int post(WebhookService.Request r, boolean hostListed) {
        try {
            URI u = URI.create(r.url());
            if (!hostListed) for (InetAddress a : InetAddress.getAllByName(u.getHost())) if (internal(a)) throw new IllegalStateException("the host resolves to an address inside the network");
            HttpRequest.Builder b = HttpRequest.newBuilder(u).timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.ofString(r.body()));
            r.headers().forEach(b::header);
            return client.send(b.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) { throw new IllegalStateException("could not reach the receiver: " + e.getClass().getSimpleName()); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("interrupted"); }
    }
}
