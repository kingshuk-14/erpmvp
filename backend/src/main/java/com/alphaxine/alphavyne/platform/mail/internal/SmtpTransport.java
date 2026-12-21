package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.springframework.stereotype.Component;

/**
 * SMTP submission with the JDK only (no mail library: Maven Central was unreachable and rule 8 asks for a licence check first; see DECISIONS).
 * EHLO, STARTTLS or implicit TLS with host-name verification, AUTH PLAIN or LOGIN, one MAIL FROM, every RCPT must be accepted (otherwise nothing is sent), DATA.
 * Authentication is never offered over an unencrypted link except to a loopback host. A server reply of 4xx is a transient failure, 5xx a refusal.
 */
@Component
public class SmtpTransport implements MailTransport {
    private static final Pattern QUEUED = Pattern.compile("(?i)(?:queued as|id[= ])\\s*([A-Za-z0-9._\\-@]+)");
    private final SecretRefs secrets;
    private Supplier<SSLSocketFactory> tls = () -> (SSLSocketFactory) SSLSocketFactory.getDefault();

    public SmtpTransport(SecretRefs secrets) { this.secrets = secrets; }

    /** For tests: a custom trust store for a self-signed fake server. */
    SmtpTransport withTls(Supplier<SSLSocketFactory> factory) { this.tls = factory; return this; }

    @Override public String name() { return "SMTP"; }

    @Override
    public List<String> configProblems(MailSettings s) {
        List<String> p = new ArrayList<>();
        if (s.host().isEmpty()) p.add("mail.smtp.host is empty");
        if (s.port() < 1 || s.port() > 65535) p.add("mail.smtp.port is not a port number");
        if (!List.of("STARTTLS", "IMPLICIT", "NONE").contains(s.tlsMode())) p.add("mail.smtp.tls_mode must be STARTTLS, IMPLICIT or NONE");
        if ("NONE".equals(s.tlsMode()) && !s.loopbackHost()) p.add("mail.smtp.tls_mode NONE is only accepted for a loopback host");
        if (!s.username().isEmpty()) {
            if (s.passwordRef().isEmpty()) p.add("mail.smtp.username is set but mail.smtp.password_ref is empty");
            else if (!SecretRefs.isReference(s.passwordRef())) p.add("mail.smtp.password_ref must be a secret reference such as env:MAIL_SMTP_PASSWORD, not a password");
        } else if (!s.passwordRef().isEmpty() && !SecretRefs.isReference(s.passwordRef())) p.add("mail.smtp.password_ref must be a secret reference such as env:MAIL_SMTP_PASSWORD, not a password");
        return p;
    }

    private static final class Session implements AutoCloseable {
        Socket socket; BufferedReader in; OutputStream out;
        @Override public void close() { try { socket.close(); } catch (IOException | RuntimeException ignored) { /* closing */ } }
    }

    private static final class Reply {
        final int code; final List<String> lines;
        Reply(int code, List<String> lines) { this.code = code; this.lines = lines; }
        String text() { return String.join(" ", lines); }
    }

    @Override
    public String send(MailSettings s, Outgoing m) throws MailTransportException {
        List<String> problems = configProblems(s);
        if (!problems.isEmpty()) throw new MailTransportException("E-mail is not configured: " + String.join("; ", problems), false);
        String password = null;
        if (!s.username().isEmpty()) {
            try { password = secrets.require(s.passwordRef()); } catch (IllegalStateException e) { throw new MailTransportException("The SMTP password reference cannot be resolved (" + e.getMessage() + ")", false); }
        }
        try (Session ses = new Session()) {
            int to = s.timeoutSeconds() * 1000;
            Socket raw = new Socket();
            raw.connect(new InetSocketAddress(s.host(), s.port()), to);
            raw.setSoTimeout(to);
            ses.socket = raw;
            if ("IMPLICIT".equals(s.tlsMode())) ses.socket = upgrade(raw, s);
            open(ses);
            Reply r = read(ses);
            expect(r, 220, "greeting");
            String helo = s.heloName().isEmpty() ? "alphavyne.invalid" : s.heloName();
            r = command(ses, "EHLO " + helo);
            expect(r, 250, "EHLO");
            boolean encrypted = "IMPLICIT".equals(s.tlsMode());
            if ("STARTTLS".equals(s.tlsMode())) {
                if (r.lines.stream().noneMatch(l -> l.toUpperCase(java.util.Locale.ROOT).startsWith("STARTTLS"))) throw new MailTransportException("The server does not offer STARTTLS; refusing to send without encryption", false);
                expect(command(ses, "STARTTLS"), 220, "STARTTLS");
                ses.socket = upgrade(ses.socket, s);
                open(ses);
                r = command(ses, "EHLO " + helo);
                expect(r, 250, "EHLO after STARTTLS");
                encrypted = true;
            }
            if (password != null) {
                if (!encrypted && !s.loopbackHost()) throw new MailTransportException("Refusing to authenticate over an unencrypted connection", false);
                authenticate(ses, r, s.username(), password);
            }
            expect(command(ses, "MAIL FROM:<" + m.fromAddress() + ">"), 250, "MAIL FROM");
            List<String> refused = new ArrayList<>();
            for (String rcpt : m.to()) {
                Reply rr = command(ses, "RCPT TO:<" + rcpt + ">");
                if (rr.code != 250 && rr.code != 251) refused.add(rcpt.replaceAll("^.*@", "...@") + " (" + rr.code + " " + rr.text() + ")");
            }
            if (!refused.isEmpty()) {
                try { command(ses, "RSET"); command(ses, "QUIT"); } catch (MailTransportException | RuntimeException ignored) { /* already failing */ }
                throw new MailTransportException("The server refused recipient(s): " + String.join(", ", refused) + "; nothing was sent", false);
            }
            expect(command(ses, "DATA"), 354, "DATA");
            String message = MimeBuilder.build(m, ZonedDateTime.now(java.time.ZoneOffset.UTC));
            ses.out.write(message.getBytes(StandardCharsets.US_ASCII));
            ses.out.write("\r\n.\r\n".getBytes(StandardCharsets.US_ASCII));
            ses.out.flush();
            Reply done = read(ses);
            expect(done, 250, "message");
            try { command(ses, "QUIT"); } catch (MailTransportException | RuntimeException ignored) { /* the message is accepted; a QUIT problem changes nothing */ }
            Matcher q = QUEUED.matcher(done.text());
            return q.find() ? q.group(1) : m.messageId();
        } catch (java.net.SocketTimeoutException e) {
            throw new MailTransportException("The mail server did not answer in time", true, e);
        } catch (IOException e) {
            throw new MailTransportException("Could not talk to the mail server: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " (" + e.getMessage() + ")"), true, e);
        }
    }

    private Socket upgrade(Socket plain, MailSettings s) throws IOException {
        SSLSocket ssl = (SSLSocket) tls.get().createSocket(plain, s.host(), s.port(), true);
        SSLParameters p = ssl.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(p);
        ssl.startHandshake();
        return ssl;
    }

    private static void open(Session s) throws IOException {
        s.in = new BufferedReader(new InputStreamReader(s.socket.getInputStream(), StandardCharsets.US_ASCII));
        s.out = s.socket.getOutputStream();
    }

    private static Reply read(Session s) throws IOException, MailTransportException {
        List<String> lines = new ArrayList<>();
        int code = 0;
        for (;;) {
            String l = s.in.readLine();
            if (l == null) throw new MailTransportException("The mail server closed the connection", true);
            if (l.length() < 3 || !Character.isDigit(l.charAt(0))) throw new MailTransportException("Unexpected reply from the mail server", true);
            code = Integer.parseInt(l.substring(0, 3));
            lines.add(l.length() > 4 ? l.substring(4) : "");
            if (l.length() == 3 || l.charAt(3) == ' ') return new Reply(code, lines);
            if (lines.size() > 200) throw new MailTransportException("Unexpected reply from the mail server", true);
        }
    }

    private static Reply command(Session s, String line) throws IOException, MailTransportException {
        s.out.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
        s.out.flush();
        return read(s);
    }

    private static void expect(Reply r, int code, String step) throws MailTransportException {
        if (r.code == code) return;
        String text = r.text();
        if (text.length() > 200) text = text.substring(0, 200);
        throw new MailTransportException("The mail server answered " + r.code + " at " + step + ": " + text, r.code >= 400 && r.code < 500);
    }

    private static void authenticate(Session s, Reply ehlo, String user, String pass) throws IOException, MailTransportException {
        String mechs = ehlo.lines.stream().filter(l -> l.toUpperCase(java.util.Locale.ROOT).startsWith("AUTH")).findFirst().orElse("").toUpperCase(java.util.Locale.ROOT);
        if (mechs.isEmpty()) throw new MailTransportException("The server offers no authentication but a user name is configured", false);
        if (mechs.contains("PLAIN")) {
            String tok = Base64.getEncoder().encodeToString(("\0" + user + "\0" + pass).getBytes(StandardCharsets.UTF_8));
            expect(command(s, "AUTH PLAIN " + tok), 235, "authentication");
        } else if (mechs.contains("LOGIN")) {
            expect(command(s, "AUTH LOGIN"), 334, "authentication");
            expect(command(s, Base64.getEncoder().encodeToString(user.getBytes(StandardCharsets.UTF_8))), 334, "authentication");
            expect(command(s, Base64.getEncoder().encodeToString(pass.getBytes(StandardCharsets.UTF_8))), 235, "authentication");
        } else throw new MailTransportException("The server offers neither AUTH PLAIN nor AUTH LOGIN", false);
    }
}
