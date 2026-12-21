package harness;

import com.alphaxine.alphavyne.platform.common.ApiExceptionHandler;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Throw-away HTTP stand-in for Spring MVC: dispatches to the REAL controllers (via their annotations), runs the REAL
 * HandlerInterceptor and ApiExceptionHandler, and serves the built front end. Jackson, Spring's argument resolution
 * and Spring Security are NOT exercised; JSON binding here is this file's own, simplified.
 */
public final class HarnessServer {
    record Route(String verb, String[] segs, Object bean, Method method, String basePath) {}

    private final List<Route> routes = new ArrayList<>();
    private final List<HandlerInterceptor> interceptors = new ArrayList<>();
    private final ApiExceptionHandler errors;
    private final org.springframework.security.oauth2.server.resource.web.BearerTokenResolver resolver;
    private final org.springframework.security.oauth2.jwt.JwtDecoder decoder;
    @SuppressWarnings("rawtypes") private final org.springframework.core.convert.converter.Converter converter;
    private final com.alphaxine.alphavyne.platform.iam.internal.ApiSecurityHandlers handlers;
    private final com.alphaxine.alphavyne.platform.iam.internal.PermissionAuthorizationManager access;

    /** Collects what a filter-level handler writes. */
    static final class Captured implements HttpServletResponse {
        int status = 200; final java.io.StringWriter body = new java.io.StringWriter();
        public void setStatus(int s) { status = s; }
        public java.io.PrintWriter getWriter() { return new java.io.PrintWriter(body); }
    }
    private final Path staticDir;
    private HttpServer server;

    public HarnessServer(MiniContext ctx, Path staticDir) {
        this.staticDir = staticDir;
        this.errors = ctx.get(ApiExceptionHandler.class);
        InterceptorRegistry reg = new InterceptorRegistry();
        for (WebMvcConfigurer c : ctx.all(WebMvcConfigurer.class)) c.addInterceptors(reg);
        interceptors.addAll(reg.interceptors);
        // The Spring Security filter chain is emulated with the REAL beans it would use (see handle()).
        this.resolver = ctx.get(org.springframework.security.oauth2.server.resource.web.BearerTokenResolver.class);
        this.decoder = ctx.get(org.springframework.security.oauth2.jwt.JwtDecoder.class);
        this.converter = ctx.get(org.springframework.core.convert.converter.Converter.class);
        this.handlers = ctx.get(com.alphaxine.alphavyne.platform.iam.internal.ApiSecurityHandlers.class);
        this.access = ctx.get(com.alphaxine.alphavyne.platform.iam.internal.PermissionAuthorizationManager.class);
        for (Object bean : ctx.all(Object.class)) {
            Class<?> c = bean.getClass();
            if (!c.isAnnotationPresent(RestController.class)) continue;
            RequestMapping rm = c.getAnnotation(RequestMapping.class);
            String base = rm == null || rm.value().length == 0 ? "" : rm.value()[0];
            for (Method m : c.getDeclaredMethods()) {
                String verb = null, path = null;
                if (m.isAnnotationPresent(GetMapping.class)) { verb = "GET"; path = m.getAnnotation(GetMapping.class).value()[0]; }
                else if (m.isAnnotationPresent(PostMapping.class)) { verb = "POST"; path = m.getAnnotation(PostMapping.class).value()[0]; }
                else if (m.isAnnotationPresent(PutMapping.class)) { verb = "PUT"; path = m.getAnnotation(PutMapping.class).value()[0]; }
                else if (m.isAnnotationPresent(PatchMapping.class)) { verb = "PATCH"; path = m.getAnnotation(PatchMapping.class).value()[0]; }
                else if (m.isAnnotationPresent(DeleteMapping.class)) { verb = "DELETE"; path = m.getAnnotation(DeleteMapping.class).value()[0]; }
                if (verb == null) continue;
                routes.add(new Route(verb, split(base + path), bean, m, base));
            }
        }
    }

    public int routeCount() { return routes.size(); }

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", this::handle);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8));
        server.start();
        return server.getAddress().getPort();
    }

    public void stop() { if (server != null) server.stop(0); }

    private static String[] split(String p) { return p.replaceAll("^/+|/+$", "").split("/"); }

    /** Emulates CorrelationIdFilter (the harness does not run servlet filters): an id per /api request, in the logging context and the X-Request-Id header. */
    private void handle(HttpExchange ex) throws IOException {
        String rid = com.alphaxine.alphavyne.platform.common.http.CorrelationId.accept(ex.getRequestHeaders().getFirst("X-Request-Id"));
        org.slf4j.MDC.put("requestId", rid);
        ex.getResponseHeaders().set("X-Request-Id", rid);
        try { handleInner(ex); } finally { org.slf4j.MDC.remove("requestId"); }
    }

    private void handleInner(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getRawPath();
            if (!path.startsWith("/api/")) { serveStatic(ex, path); return; }
            String[] segs = split(path);
            Route route = null;
            Map<String, String> vars = new LinkedHashMap<>();
            boolean pathMatched = false;
            for (Route r : routes) {
                Map<String, String> v = match(r.segs, segs);
                if (v == null) continue;
                pathMatched = true;
                // Spring prefers the more specific pattern (/twin/scope over /twin/{equipment}); reflection order of getDeclaredMethods() is unspecified, so rank by number of variables.
                if (r.verb.equals(ex.getRequestMethod()) && (route == null || v.size() < vars.size())) { route = r; vars = v; }
            }
            if (route == null) { send(ex, pathMatched ? 405 : 404, Map.of("errors", List.of(pathMatched ? "Method not allowed." : "Not found."))); return; }

            final String reqPath = path;
            HttpServletRequest req = new HttpServletRequest() {
                public String getHeader(String name) { return ex.getRequestHeaders().getFirst(name); }
                public String getRequestURI() { return reqPath; }
            };
            Captured res = new Captured();
            // --- emulated filter chain: BearerTokenAuthenticationFilter (resolver, decoder, converter) ---
            org.springframework.security.core.Authentication auth = null;
            try {
                String tok = resolver.resolve(req);
                if (tok != null) {
                    @SuppressWarnings("unchecked") var a = (org.springframework.security.core.Authentication) converter.convert(decoder.decode(tok));
                    auth = a;
                }
            } catch (org.springframework.security.oauth2.jwt.JwtException | org.springframework.security.core.AuthenticationException e) {
                var ae = e instanceof org.springframework.security.core.AuthenticationException x ? x
                        : new org.springframework.security.authentication.BadCredentialsException("Invalid or expired token.");
                handlers.commence(req, res, ae);
                send(ex, res.status, Json.parseObject(res.body.toString()));
                return;
            }
            org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
            final org.springframework.security.core.Authentication authFinal = auth;
            HandlerMethod hm = new HandlerMethod(route.bean, route.method);
            int status = 200;
            Object body = null;
            Exception failure = null;
            try {
                for (HandlerInterceptor i : interceptors) if (!i.preHandle(req, res, hm)) return;
                // --- emulated method security: AuthorizationManagerBeforeMethodInterceptor around the handler ---
                final Route rt = route;
                var mi = new org.aopalliance.intercept.MethodInvocation() {
                    public Method getMethod() { return rt.method; }
                    public Object getThis() { return rt.bean; }
                };
                com.alphaxine.alphavyne.platform.security.CurrentUser.clear();
                if (authFinal instanceof com.alphaxine.alphavyne.platform.iam.internal.PrincipalAuthentication pa)
                    com.alphaxine.alphavyne.platform.security.CurrentUser.set(pa.principal());   // CurrentUserFilter
                access.check(() -> authFinal, mi);
                Object[] args = bind(route, vars, ex);
                route.method.setAccessible(true);
                body = route.method.invoke(route.bean, args);
                ResponseStatus rs = route.method.getAnnotation(ResponseStatus.class);
                status = rs == null ? 200 : rs.value().value();
                if (route.method.getReturnType() == void.class) body = null;
            } catch (InvocationTargetException ite) {
                failure = ite.getCause() instanceof Exception e ? e : new RuntimeException(ite.getCause());
            } catch (Exception e) {
                failure = e;
            } finally {
                for (HandlerInterceptor i : interceptors) { try { i.afterCompletion(req, res, hm, failure); } catch (Exception ignored) { } }
                com.alphaxine.alphavyne.platform.security.CurrentUser.clear();
                org.springframework.security.core.context.SecurityContextHolder.clearContext();
            }
            if (failure != null) {
                ResponseEntity<Map<String, Object>> r = failure instanceof PlatformException pe ? errors.platform(pe)
                        : failure instanceof HttpMessageNotReadableException h ? errors.unreadable(h) : errors.unexpected(failure);
                send(ex, r.statusValue(), r.getBody());
                return;
            }
            send(ex, status, body);
        } catch (Throwable t) {
            t.printStackTrace();
            send(ex, 500, Map.of("errors", List.of("harness failure: " + t)));
        }
    }

    private static Map<String, String> match(String[] pattern, String[] actual) {
        if (pattern.length != actual.length) return null;
        Map<String, String> vars = new LinkedHashMap<>();
        for (int i = 0; i < pattern.length; i++) {
            if (pattern[i].startsWith("{")) vars.put(pattern[i].substring(1, pattern[i].length() - 1), URLDecoder.decode(actual[i], StandardCharsets.UTF_8));
            else if (!pattern[i].equals(actual[i])) return null;
        }
        return vars;
    }

    private Object[] bind(Route r, Map<String, String> vars, HttpExchange ex) throws IOException {
        Map<String, String> query = new LinkedHashMap<>();
        String q = ex.getRequestURI().getRawQuery();
        if (q != null) for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            query.put(URLDecoder.decode(i < 0 ? kv : kv.substring(0, i), StandardCharsets.UTF_8), i < 0 ? "" : URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        Parameter[] ps = r.method.getParameters();
        Type[] gts = r.method.getGenericParameterTypes();
        Object[] out = new Object[ps.length];
        for (int i = 0; i < ps.length; i++) {
            if (ps[i].isAnnotationPresent(PathVariable.class)) {
                PathVariable pv = ps[i].getAnnotation(PathVariable.class);
                out[i] = convert(vars.get(pv.value().isEmpty() ? pv.name() : pv.value()), ps[i].getType());
            } else if (ps[i].isAnnotationPresent(RequestParam.class)) {
                RequestParam rp = ps[i].getAnnotation(RequestParam.class);
                String name = rp.value().isEmpty() ? rp.name() : rp.value();
                String v = query.get(name);
                if (v == null && !"\u0000".equals(rp.defaultValue())) v = rp.defaultValue();
                if (v == null && rp.required()) throw new HttpMessageNotReadableException("missing " + name);
                out[i] = v == null ? null : convert(v, ps[i].getType());
            } else if (ps[i].isAnnotationPresent(RequestHeader.class)) {
                RequestHeader rh = ps[i].getAnnotation(RequestHeader.class);
                out[i] = ex.getRequestHeaders().getFirst(rh.value().isEmpty() ? rh.name() : rh.value());
            } else if (ps[i].isAnnotationPresent(RequestBody.class)) {
                String text = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                try { out[i] = Binder.bind(text.isBlank() ? null : Json.parse(text), gts[i]); }
                catch (RuntimeException e) { throw new HttpMessageNotReadableException(e.getMessage()); }
            }
        }
        return out;
    }

    private static Object convert(String v, Class<?> t) {
        try {
            if (t == String.class) return v;
            if (t == int.class || t == Integer.class) return Integer.parseInt(v);
            if (t == long.class || t == Long.class) return Long.parseLong(v);
            if (t == LocalDate.class) return LocalDate.parse(v);
            if (t == boolean.class || t == Boolean.class) return Boolean.parseBoolean(v);
            if (t.isEnum()) { @SuppressWarnings({"unchecked", "rawtypes"}) Object e = Enum.valueOf((Class) t, v); return e; }
        } catch (RuntimeException e) {
            throw new HttpMessageNotReadableException("bad parameter " + v);
        }
        throw new IllegalStateException("harness cannot convert to " + t);
    }

    // ---- binding / writing ----------------------------------------------------------------------------

    static final class Binder {
        @SuppressWarnings({"unchecked", "rawtypes"})
        static Object bind(Object j, Type t) {
            if (j == null) return null;
            Class<?> c = t instanceof Class<?> k ? k : (Class<?>) ((ParameterizedType) t).getRawType();
            if (c == Object.class) return j;
            if (c == String.class) { if (!(j instanceof String)) throw new IllegalArgumentException("expected string"); return j; }
            if (c == Integer.class || c == int.class) { if (!(j instanceof Long l)) throw new IllegalArgumentException("expected integer"); return l.intValue(); }
            if (c == Long.class || c == long.class) { if (!(j instanceof Long)) throw new IllegalArgumentException("expected integer (decimals are rejected)"); return j; }
            if (c == Boolean.class || c == boolean.class) { if (!(j instanceof Boolean)) throw new IllegalArgumentException("expected boolean"); return j; }
            if (c == LocalDate.class) return LocalDate.parse((String) j);
            if (c == java.math.BigDecimal.class) {
                if (j instanceof java.math.BigDecimal bd) return bd;
                if (j instanceof String str) return new java.math.BigDecimal(str);
                if (j instanceof Long l) return java.math.BigDecimal.valueOf(l);
                if (j instanceof Double d) return java.math.BigDecimal.valueOf(d);
                throw new IllegalArgumentException("expected a number");
            }
            if (c.isEnum()) return Enum.valueOf((Class) c, (String) j);
            if (c == Map.class) {
                if (!(j instanceof Map<?, ?> m)) throw new IllegalArgumentException("expected object");
                Type vt = t instanceof ParameterizedType pt ? pt.getActualTypeArguments()[1] : Object.class;
                Map<String, Object> out = new LinkedHashMap<>();
                m.forEach((k, v) -> out.put((String) k, bind(v, vt)));
                return out;
            }
            if (c == List.class) {
                if (!(j instanceof List<?> l)) throw new IllegalArgumentException("expected array");
                Type et = t instanceof ParameterizedType pt ? pt.getActualTypeArguments()[0] : Object.class;
                List<Object> out = new ArrayList<>();
                for (Object o : l) out.add(bind(o, et));
                return out;
            }
            if (c.isRecord()) {
                if (!(j instanceof Map<?, ?> m)) throw new IllegalArgumentException("expected object");
                RecordComponent[] rc = c.getRecordComponents();
                Object[] args = new Object[rc.length];
                Class<?>[] types = new Class<?>[rc.length];
                for (int i = 0; i < rc.length; i++) {
                    types[i] = rc[i].getType();
                    Object v = bind(m.get(rc[i].getName()), rc[i].getGenericType());
                    if (v == null && types[i].isPrimitive()) throw new IllegalArgumentException("missing " + rc[i].getName());
                    args[i] = v;
                }
                try { var k = c.getDeclaredConstructor(types); k.setAccessible(true); return k.newInstance(args); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }
            throw new IllegalStateException("harness cannot bind " + t);
        }
    }

    static Object plain(Object o) {
        if (o == null || o instanceof String || o instanceof Number || o instanceof Boolean) return o;
        if (o instanceof Enum<?> e) return e.name();
        if (o instanceof LocalDate || o instanceof Instant) return o.toString();
        if (o instanceof Map<?, ?> m) { Map<String, Object> out = new LinkedHashMap<>(); m.forEach((k, v) -> out.put(String.valueOf(k), plain(v))); return out; }
        if (o instanceof Collection<?> c) { List<Object> out = new ArrayList<>(); for (Object x : c) out.add(plain(x)); return out; }
        if (o.getClass().isRecord()) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (RecordComponent rc : o.getClass().getRecordComponents()) {
                try { Method a = rc.getAccessor(); a.setAccessible(true); out.put(rc.getName(), plain(a.invoke(o))); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }
            return out;
        }
        throw new IllegalStateException("harness cannot write " + o.getClass());
    }

    private void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = body == null ? new byte[0] : Json.write(plain(body)).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, status == 204 ? -1 : bytes.length == 0 ? -1 : bytes.length);
        if (status != 204 && bytes.length > 0) try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
        ex.close();
    }

    private void serveStatic(HttpExchange ex, String path) throws IOException {
        if (staticDir == null) { send(ex, 404, Map.of("errors", List.of("no static dir"))); return; }
        Path f = staticDir.resolve(path.replaceFirst("^/", "")).normalize();
        if (!f.startsWith(staticDir) || !Files.isRegularFile(f)) f = staticDir.resolve("index.html");
        String n = f.getFileName().toString();
        String ct = n.endsWith(".js") ? "text/javascript" : n.endsWith(".css") ? "text/css" : n.endsWith(".html") ? "text/html" : n.endsWith(".svg") ? "image/svg+xml" : "application/octet-stream";
        byte[] b = Files.readAllBytes(f);
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        ex.close();
    }
}
