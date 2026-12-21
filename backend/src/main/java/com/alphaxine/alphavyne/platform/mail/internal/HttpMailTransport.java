package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The pluggable HTTP seam: one JSON document per message POSTed to a relay (transport HTTP). Deliberately generic: it is NOT the AWS SES API (that needs SigV4 request
 * signing, which is not built); an SES account is reached through its SMTP interface with the SMTP transport, or through a small relay that speaks this JSON. No credential is built in:
 * the bearer token is a secret reference. Document: {from, fromName, replyTo, to[], subject, body, messageId, attachments[{fileName, contentType, contentBase64}]}.
 * The relay answers 2xx with {"messageId": "..."} (or {"MessageId": "..."}); anything else is a failure.
 */
@Component
public class HttpMailTransport implements MailTransport {
    private final SecretRefs secrets;

    public HttpMailTransport(SecretRefs secrets) { this.secrets = secrets; }

    @Override public String name() { return "HTTP"; }

    @Override
    public List<String> configProblems(MailSettings s) {
        List<String> p = new ArrayList<>();
        if (s.httpEndpoint().isEmpty()) { p.add("mail.http.endpoint is empty"); return p; }
        URI u;
        try { u = URI.create(s.httpEndpoint()); } catch (IllegalArgumentException e) { p.add("mail.http.endpoint is not a URL"); return p; }
        String host = u.getHost() == null ? "" : u.getHost();
        boolean loop = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
        if (!"https".equalsIgnoreCase(u.getScheme()) && !("http".equalsIgnoreCase(u.getScheme()) && loop)) p.add("mail.http.endpoint must be https (plain http only for a loopback host)");
        if (!s.httpTokenRef().isEmpty() && !SecretRefs.isReference(s.httpTokenRef())) p.add("mail.http.token_ref must be a secret reference such as env:MAIL_HTTP_TOKEN, not a token");
        return p;
    }

    @Override
    public String send(MailSettings s, Outgoing m) throws MailTransportException {
        List<String> problems = configProblems(s);
        if (!problems.isEmpty()) throw new MailTransportException("E-mail is not configured: " + String.join("; ", problems), false);
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("from", m.fromAddress()); doc.put("fromName", m.fromName()); doc.put("replyTo", m.replyTo()); doc.put("to", m.to()); doc.put("subject", m.subject()); doc.put("body", m.body()); doc.put("messageId", m.messageId());
        if (m.attachment() != null) doc.put("attachments", List.of(Map.of("fileName", m.attachment().fileName(), "contentType", String.valueOf(m.attachment().contentType()), "contentBase64", Base64.getEncoder().encodeToString(m.attachment().content()))));
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(s.httpEndpoint())).timeout(Duration.ofSeconds(s.timeoutSeconds())).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(doc)));
        if (!s.httpTokenRef().isEmpty()) {
            try { rb.header("Authorization", "Bearer " + secrets.require(s.httpTokenRef())); } catch (IllegalStateException e) { throw new MailTransportException("The relay token reference cannot be resolved (" + e.getMessage() + ")", false); }
        }
        try {
            HttpResponse<String> r = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(s.timeoutSeconds())).build().send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) throw new MailTransportException("The relay answered HTTP " + r.statusCode(), r.statusCode() >= 500 || r.statusCode() == 429);
            try {
                Map<String, Object> j = Json.parseObject(r.body());
                Object id = j.get("messageId") != null ? j.get("messageId") : j.get("MessageId");
                return id == null ? m.messageId() : String.valueOf(id);
            } catch (RuntimeException e) { return m.messageId(); }
        } catch (IOException e) {
            throw new MailTransportException("Could not reach the relay: " + e.getClass().getSimpleName(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailTransportException("Interrupted while sending", true, e);
        }
    }
}
