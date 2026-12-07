package com.alphaxine.alphavyne.platform.ai.internal;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;

/** java.net.http client: per-request timeout, exponential backoff (200 ms, 400 ms, ...) on I/O errors, 429 and 5xx, never on other 4xx. */
@Component
public class JdkHttpTransport implements HttpTransport {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final long backoffMillis;

    public JdkHttpTransport(@org.springframework.beans.factory.annotation.Value("${alphavyne.ai.retry-backoff-millis:200}") long backoffMillis) {
        this.backoffMillis = backoffMillis;
    }

    @Override
    public Response post(String url, Map<String, String> headers, String body, int timeoutSeconds, int maxRetries) {
        ProviderException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                try { Thread.sleep(backoffMillis << (attempt - 1)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                        .POST(HttpRequest.BodyPublishers.ofString(body));
                headers.forEach(b::header);
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                int s = r.statusCode();
                if (s == 429 || s >= 500) { last = new ProviderException("Provider answered HTTP " + s, s); continue; }
                if (s >= 400) throw new ProviderException("Provider refused the request (HTTP " + s + ")", s);
                return new Response(s, r.body());
            } catch (IOException e) {
                last = new ProviderException("Provider not reachable: " + e.getClass().getSimpleName(), 0);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProviderException("Interrupted", 0);
            }
        }
        throw last != null ? last : new ProviderException("Provider call failed", 0);
    }
}
