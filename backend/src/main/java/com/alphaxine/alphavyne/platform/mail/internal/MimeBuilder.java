package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.mail.internal.MailTransport.Outgoing;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;

/** Builds the RFC 5322 message. Bodies and attachments are base64, so no line is long and no dot-stuffing or encoding question arises; headers are ASCII or RFC 2047 encoded words. */
final class MimeBuilder {
    private static final Base64.Encoder MIME = Base64.getMimeEncoder(76, new byte[] {'\r', '\n'});
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH);

    private MimeBuilder() {}

    static String header(String s) {
        String one = s.replaceAll("[\\r\\n]+", " ").trim();
        for (int i = 0; i < one.length(); i++) if (one.charAt(i) > 126 || one.charAt(i) < 32) return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(one.getBytes(StandardCharsets.UTF_8)) + "?=";
        return one;
    }

    static String build(Outgoing m, ZonedDateTime now) {
        StringBuilder b = new StringBuilder();
        String from = m.fromName().isEmpty() ? "<" + m.fromAddress() + ">" : header(m.fromName()).replace("\"", "") + " <" + m.fromAddress() + ">";
        b.append("From: ").append(from).append("\r\n");
        b.append("To: ").append(String.join(", ", m.to())).append("\r\n");
        if (!m.replyTo().isEmpty()) b.append("Reply-To: ").append(m.replyTo()).append("\r\n");
        b.append("Subject: ").append(header(m.subject())).append("\r\n");
        b.append("Date: ").append(DATE.format(now.withZoneSameInstant(ZoneOffset.UTC))).append("\r\n");
        b.append("Message-ID: <").append(m.messageId()).append(">\r\n");
        b.append("MIME-Version: 1.0\r\n");
        byte[] body = m.body().getBytes(StandardCharsets.UTF_8);
        if (m.attachment() == null) {
            b.append("Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n").append(MIME.encodeToString(body)).append("\r\n");
        } else {
            String boundary = "=_av_" + m.messageId().replaceAll("[^A-Za-z0-9]", "");
            String name = m.attachment().fileName().replaceAll("[^A-Za-z0-9._\\-]", "_");
            b.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n\r\n");
            b.append("--").append(boundary).append("\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n").append(MIME.encodeToString(body)).append("\r\n");
            String ct = m.attachment().contentType() == null || m.attachment().contentType().isBlank() || m.attachment().contentType().matches(".*[\\r\\n;\"].*") ? "application/octet-stream" : m.attachment().contentType();
            b.append("--").append(boundary).append("\r\nContent-Type: ").append(ct).append("; name=\"").append(name).append("\"\r\nContent-Transfer-Encoding: base64\r\nContent-Disposition: attachment; filename=\"")
                    .append(name).append("\"\r\n\r\n").append(MIME.encodeToString(m.attachment().content())).append("\r\n--").append(boundary).append("--\r\n");
        }
        return b.toString();
    }
}
