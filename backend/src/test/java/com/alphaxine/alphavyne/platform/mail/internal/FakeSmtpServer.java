package com.alphaxine.alphavyne.platform.mail.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/** A minimal in-process SMTP server on the loopback interface (no external network). Records what a client sends; can demand AUTH, offer STARTTLS, refuse recipients or fail the DATA step. */
public final class FakeSmtpServer implements AutoCloseable {
    public record Received(String from, List<String> rcpts, String data, String authUser) {}

    public final ServerSocket server;
    public final List<Received> messages = new CopyOnWriteArrayList<>();
    public final List<String> commands = new CopyOnWriteArrayList<>();
    volatile String user, pass;                       // set to demand AUTH PLAIN/LOGIN
    volatile SSLContext tls;                          // set to offer STARTTLS
    public volatile Predicate<String> rejectRcpt = r -> false;
    public volatile int dataReply = 250;                     // e.g. 451 to fail transiently
    volatile boolean offerAuthLoginOnly;
    volatile boolean tlsEstablished;
    private int seq = 0;
    private final Thread thread;

    public FakeSmtpServer() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        thread = new Thread(() -> { while (!server.isClosed()) { try (Socket s = server.accept()) { serve(s); } catch (IOException e) { /* closed or client gone */ } } }, "fake-smtp");
        thread.setDaemon(true);
        thread.start();
    }

    public int port() { return server.getLocalPort(); }

    private static void reply(OutputStream o, String s) throws IOException { o.write((s + "\r\n").getBytes(StandardCharsets.US_ASCII)); o.flush(); }

    private void serve(Socket sock) throws IOException {
        Socket cur = sock;
        BufferedReader in = new BufferedReader(new InputStreamReader(cur.getInputStream(), StandardCharsets.US_ASCII));
        OutputStream out = cur.getOutputStream();
        reply(out, "220 fake.smtp ESMTP");
        String from = null, authUser = null; List<String> rcpts = new ArrayList<>(); boolean authed = false;
        for (String line; (line = in.readLine()) != null; ) {
            commands.add(line.startsWith("AUTH") || line.length() > 40 && line.matches("[A-Za-z0-9+/=]+") ? "AUTH..." : line);
            String u = line.toUpperCase(java.util.Locale.ROOT);
            if (u.startsWith("EHLO")) {
                List<String> ext = new ArrayList<>(List.of("fake.smtp"));
                if (tls != null && !tlsEstablished) ext.add("STARTTLS");
                if (user != null) ext.add(offerAuthLoginOnly ? "AUTH LOGIN" : "AUTH PLAIN LOGIN");
                for (int i = 0; i < ext.size(); i++) reply(out, "250" + (i == ext.size() - 1 ? " " : "-") + ext.get(i));
            } else if (u.startsWith("STARTTLS") && tls != null) {
                reply(out, "220 go ahead");
                SSLSocket ssl = (SSLSocket) tls.getSocketFactory().createSocket(cur, null, cur.getPort(), true);
                ssl.setUseClientMode(false);
                ssl.startHandshake();
                tlsEstablished = true;
                cur = ssl;
                in = new BufferedReader(new InputStreamReader(cur.getInputStream(), StandardCharsets.US_ASCII));
                out = cur.getOutputStream();
            } else if (u.startsWith("AUTH PLAIN ")) {
                String[] p = new String(Base64.getDecoder().decode(line.substring(11).trim()), StandardCharsets.UTF_8).split("\0");
                if (p.length == 3 && p[1].equals(user) && p[2].equals(pass)) { authed = true; authUser = p[1]; reply(out, "235 ok"); } else reply(out, "535 bad credentials");
            } else if (u.equals("AUTH LOGIN")) {
                reply(out, "334 VXNlcm5hbWU6");
                String un = new String(Base64.getDecoder().decode(in.readLine().trim()), StandardCharsets.UTF_8);
                reply(out, "334 UGFzc3dvcmQ6");
                String pw = new String(Base64.getDecoder().decode(in.readLine().trim()), StandardCharsets.UTF_8);
                if (un.equals(user) && pw.equals(pass)) { authed = true; authUser = un; reply(out, "235 ok"); } else reply(out, "535 bad credentials");
            } else if (u.startsWith("MAIL FROM:")) {
                if (user != null && !authed) { reply(out, "530 authentication required"); continue; }
                from = line.substring(10).replaceAll("[<>]", "").trim(); rcpts = new ArrayList<>(); reply(out, "250 ok");
            } else if (u.startsWith("RCPT TO:")) {
                String r = line.substring(8).replaceAll("[<>]", "").trim();
                if (rejectRcpt.test(r)) reply(out, "550 5.1.1 no such user"); else { rcpts.add(r); reply(out, "250 ok"); }
            } else if (u.equals("DATA")) {
                reply(out, "354 end with .");
                StringBuilder sb = new StringBuilder();
                for (String l; (l = in.readLine()) != null && !l.equals("."); ) sb.append(l).append("\r\n");
                if (dataReply != 250) { reply(out, dataReply + " try again later"); continue; }
                messages.add(new Received(from, rcpts, sb.toString(), authUser));
                reply(out, "250 2.0.0 Ok: queued as QID" + (++seq));
            } else if (u.equals("RSET")) reply(out, "250 ok");
            else if (u.equals("QUIT")) { reply(out, "221 bye"); return; }
            else reply(out, "502 not implemented");
        }
    }

    @Override public void close() { try { server.close(); } catch (IOException ignored) { /* closing */ } }
}
