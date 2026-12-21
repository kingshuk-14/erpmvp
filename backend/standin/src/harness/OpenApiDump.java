package harness;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OFFLINE substitute for springdoc: reads the compiled @RestController classes by reflection and writes an OpenAPI 3.0 document
 * (paths, verbs, path/query parameters, request and response schemas from records, x-permission from @RequirePermission).
 * Usage: OpenApiDump <mainClassesDir> <out.json>. It reads the same annotations springdoc reads, but it is NOT springdoc: generics beyond
 * List/Map/Optional, polymorphism and Jackson annotations are not modelled (such types become "object"). With a real build, springdoc
 * (/v3/api-docs, enabled by OPENAPI_ENABLED=true) is the authority and frontend/scripts/gen-api-client.mjs accepts its output unchanged.
 */
public final class OpenApiDump {
    static final Map<String, Object> schemas = new TreeMap<>();

    public static void main(String[] a) throws Exception {
        Path root = Path.of(a[0]);
        List<Class<?>> controllers = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class") && !f.toString().contains("$")).sorted()::iterator) {
                String n = root.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", "");
                if (!n.startsWith("com.alphaxine.alphavyne.")) continue;
                Class<?> c = Class.forName(n);
                if (c.isAnnotationPresent(RestController.class)) controllers.add(c);
            }
        }
        controllers.sort(Comparator.comparing(Class::getName));
        Map<String, Object> paths = new TreeMap<>();
        for (Class<?> c : controllers) {
            RequestMapping rm = c.getAnnotation(RequestMapping.class);
            String base = rm == null || rm.value().length == 0 ? "" : rm.value()[0];
            String tag = c.getSimpleName().replace("Controller", "");
            List<Method> ms = new ArrayList<>(List.of(c.getDeclaredMethods()));
            ms.sort(Comparator.comparing(Method::getName));
            for (Method m : ms) {
                String verb, sub;
                if (m.isAnnotationPresent(GetMapping.class)) { verb = "get"; sub = first(m.getAnnotation(GetMapping.class).value()); }
                else if (m.isAnnotationPresent(PostMapping.class)) { verb = "post"; sub = first(m.getAnnotation(PostMapping.class).value()); }
                else if (m.isAnnotationPresent(PutMapping.class)) { verb = "put"; sub = first(m.getAnnotation(PutMapping.class).value()); }
                else if (m.isAnnotationPresent(DeleteMapping.class)) { verb = "delete"; sub = first(m.getAnnotation(DeleteMapping.class).value()); }
                else continue;
                String path = base + sub;
                Map<String, Object> op = new LinkedHashMap<>();
                op.put("tags", List.of(tag));
                op.put("operationId", tag + "_" + m.getName() + (overloaded(c, m) ? "_" + sub.replaceAll("[^A-Za-z0-9]+", "_") : ""));
                List<Object> params = new ArrayList<>();
                for (Parameter p : m.getParameters()) {
                    if (p.isAnnotationPresent(PathVariable.class)) {
                        PathVariable pv = p.getAnnotation(PathVariable.class);
                        params.add(param(pv.value().isEmpty() ? pv.name() : pv.value(), "path", true, schemaOf(p.getParameterizedType())));
                    } else if (p.isAnnotationPresent(RequestParam.class)) {
                        RequestParam rp = p.getAnnotation(RequestParam.class);
                        params.add(param(rp.value().isEmpty() ? rp.name() : rp.value(), "query", rp.required() && "\u0000".equals(rp.defaultValue()), schemaOf(p.getParameterizedType())));
                    } else if (p.isAnnotationPresent(RequestBody.class)) {
                        op.put("requestBody", Map.of("required", true, "content", Map.of("application/json", Map.of("schema", schemaOf(p.getParameterizedType())))));
                    }
                }
                if (!params.isEmpty()) op.put("parameters", params);
                Type rt = m.getGenericReturnType();
                Map<String, Object> ok = new LinkedHashMap<>();
                ok.put("description", "OK");
                if (rt != void.class && rt != Void.class) ok.put("content", Map.of("application/json", Map.of("schema", schemaOf(rt))));
                op.put("responses", Map.of("200", ok, "default", Map.of("description", "Error: {\"errors\":[...]}")));
                RequirePermission rq = m.getAnnotation(RequirePermission.class);
                if (rq != null) op.put("x-permission", rq.value());
                else if (m.isAnnotationPresent(PublicEndpoint.class)) op.put("x-permission", "PUBLIC");
                else if (m.isAnnotationPresent(RequireAuthenticated.class)) op.put("x-permission", "AUTHENTICATED");
                ((Map<String, Object>) paths.computeIfAbsent(path.isEmpty() ? "/" : path, k -> new TreeMap<String, Object>())).put(verb, op);
            }
        }
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("openapi", "3.0.3");
        doc.put("info", Map.of("title", "AlphaVyne API", "version", "0.2.0", "description", "Generated offline from controller annotations by harness.OpenApiDump (not springdoc). Every operation carries x-permission."));
        doc.put("paths", paths);
        doc.put("components", Map.of("schemas", schemas, "securitySchemes", Map.of("bearer", Map.of("type", "http", "scheme", "bearer"))));
        doc.put("security", List.of(Map.of("bearer", List.of())));
        Files.writeString(Path.of(a[1]), prettyPrint(Json.write(doc)) + "\n");
        System.out.println("operations=" + paths.values().stream().mapToInt(v -> ((Map<?, ?>) v).size()).sum() + " paths=" + paths.size() + " schemas=" + schemas.size() + " -> " + a[1]);
    }

    static String first(String[] v) { return v.length == 0 ? "" : v[0]; }

    static boolean overloaded(Class<?> c, Method m) {
        return Stream.of(c.getDeclaredMethods()).filter(x -> x.getName().equals(m.getName()) && !Modifier.isPrivate(x.getModifiers()) && (x.isAnnotationPresent(GetMapping.class) || x.isAnnotationPresent(PostMapping.class)
                || x.isAnnotationPresent(PutMapping.class) || x.isAnnotationPresent(DeleteMapping.class))).count() > 1;
    }

    static Map<String, Object> param(String name, String in, boolean required, Object schema) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("name", name); p.put("in", in); p.put("required", required); p.put("schema", schema);
        return p;
    }

    static Object schemaOf(Type t) {
        if (t instanceof ParameterizedType pt) {
            Class<?> raw = (Class<?>) pt.getRawType();
            Type arg = pt.getActualTypeArguments()[0];
            if (Collection.class.isAssignableFrom(raw)) return Map.of("type", "array", "items", schemaOf(arg));
            if (raw == java.util.Optional.class) return schemaOf(arg);
            if (Map.class.isAssignableFrom(raw)) return Map.of("type", "object", "additionalProperties", pt.getActualTypeArguments().length > 1 ? schemaOf(pt.getActualTypeArguments()[1]) : Map.of());
            return Map.of("type", "object");
        }
        if (!(t instanceof Class<?> c)) return Map.of("type", "object");
        if (c == String.class || c == java.time.LocalDate.class || c == java.time.Instant.class || c == java.time.OffsetDateTime.class || c == java.util.UUID.class || c.isEnum())
            return c == java.time.LocalDate.class ? Map.of("type", "string", "format", "date") : c == java.time.Instant.class || c == java.time.OffsetDateTime.class ? Map.of("type", "string", "format", "date-time") : Map.of("type", "string");
        if (c == long.class || c == Long.class) return Map.of("type", "integer", "format", "int64");
        if (c == int.class || c == Integer.class || c == short.class || c == Short.class) return Map.of("type", "integer", "format", "int32");
        if (c == boolean.class || c == Boolean.class) return Map.of("type", "boolean");
        if (c == double.class || c == Double.class || c == float.class || c == java.math.BigDecimal.class) return Map.of("type", "number");
        if (c == Object.class || c == Map.class) return Map.of("type", "object");
        if (c.isArray()) return Map.of("type", "array", "items", schemaOf(c.getComponentType()));
        if (c.isRecord() && c.getName().startsWith("com.alphaxine.")) {
            String name = c.getName().substring("com.alphaxine.alphavyne.".length()).replace('.', '_').replace('$', '_');
            if (!schemas.containsKey(name)) {
                schemas.put(name, Map.of("type", "object"));            // placeholder against recursion
                Map<String, Object> props = new LinkedHashMap<>();
                for (RecordComponent rc : c.getRecordComponents()) props.put(rc.getName(), schemaOf(rc.getGenericType()));
                schemas.put(name, Map.of("type", "object", "properties", props));
            }
            return Map.of("$ref", "#/components/schemas/" + name);
        }
        return Map.of("type", "object");
    }

    /** Small pretty printer so the committed file diffs well. */
    static String prettyPrint(String json) {
        StringBuilder out = new StringBuilder();
        int depth = 0; boolean inStr = false;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (inStr) { out.append(ch); if (ch == '\\') out.append(json.charAt(++i)); else if (ch == '"') inStr = false; continue; }
            switch (ch) {
                case '"' -> { inStr = true; out.append(ch); }
                case '{', '[' -> {
                    char close = ch == '{' ? '}' : ']';
                    if (json.charAt(i + 1) == close) { out.append(ch).append(close); i++; }
                    else { out.append(ch).append('\n').append("  ".repeat(++depth)); }
                }
                case '}', ']' -> out.append('\n').append("  ".repeat(--depth)).append(ch);
                case ',' -> out.append(",\n").append("  ".repeat(depth));
                case ':' -> out.append(": ");
                default -> out.append(ch);
            }
        }
        return out.toString();
    }
}
