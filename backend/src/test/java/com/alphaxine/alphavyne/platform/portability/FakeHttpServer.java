package com.alphaxine.alphavyne.platform.portability;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A local fake of a cloud HTTP API: one handler, records every request. */
final class FakeHttpServer implements AutoCloseable {
    record Req(String method, String path, String query, Map<String, String> headers, byte[] body) {}
    record Resp(int status, String contentType, byte[] body) {
        static Resp ok(String type, byte[] b) { return new Resp(200, type, b); }
        static Resp status(int s) { return new Resp(s, "text/plain", new byte[0]); }
    }
    interface Handler { Resp handle(Req r) throws Exception; }

    final HttpServer server;
    final List<Req> requests = new ArrayList<>();
    final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    FakeHttpServer(Handler h) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", (HttpExchange x) -> {
            Map<String, String> hd = new java.util.LinkedHashMap<>();
            x.getRequestHeaders().forEach((k, v) -> hd.put(k.toLowerCase(), String.join(",", v)));
            Req r = new Req(x.getRequestMethod(), x.getRequestURI().getRawPath(), x.getRequestURI().getRawQuery(), hd, x.getRequestBody().readAllBytes());
            synchronized (requests) { requests.add(r); }
            Resp p;
            try { p = h.handle(r); } catch (Exception e) { p = Resp.status(500); }
            x.getResponseHeaders().add("Content-Type", p.contentType());
            boolean head = x.getRequestMethod().equals("HEAD");
            x.sendResponseHeaders(p.status(), head ? -1 : (p.body().length == 0 ? -1 : p.body().length));
            if (!head && p.body().length > 0) x.getResponseBody().write(p.body());
            x.close();
        });
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    @Override public void close() { server.stop(0); }
}
