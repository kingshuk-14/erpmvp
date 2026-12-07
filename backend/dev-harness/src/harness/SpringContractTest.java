package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Wave 6. Rules that REAL Spring enforces at start-up or on the first request and that the reflection container (MiniContext) and the in-memory HTTP
 * server do not: bean-name collisions, constructor choice, proxyability (CGLIB cannot subclass a final class or advise a private/final method),
 * duplicate and invalid request mappings, @PathVariable names, @Value keys without default, mutually ambiguous @ExceptionHandler methods, and
 * JUnit's own rules for test methods. Runs from the backend directory (reads src/main/resources/application.yml).
 */
class SpringContractTest {
    private static final List<Class<?>> MAIN = new ArrayList<>();
    static {
        try {
            Path root = Path.of(com.alphaxine.alphavyne.AlphaVyneApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            try (Stream<Path> s = Files.walk(root.resolve("com"))) {
                for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class")).sorted()::iterator)
                    MAIN.add(Class.forName(root.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", "")));
            }
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static boolean stereotype(Class<?> c) {
        return c.isAnnotationPresent(Component.class) || c.isAnnotationPresent(Service.class) || c.isAnnotationPresent(Repository.class)
                || c.isAnnotationPresent(RestController.class) || c.isAnnotationPresent(RestControllerAdvice.class) || c.isAnnotationPresent(Configuration.class);
    }
    private static List<Class<?>> beans() {
        List<Class<?>> out = new ArrayList<>();
        for (Class<?> c : MAIN) if (stereotype(c) && !c.isInterface() && !c.isEnum() && !c.isAnnotation() && !Modifier.isAbstract(c.getModifiers()) && !c.isAnonymousClass()) out.add(c);
        return out;
    }
    private static String dec(String n) { return n.length() > 1 && Character.isUpperCase(n.charAt(0)) && Character.isUpperCase(n.charAt(1)) ? n : Character.toLowerCase(n.charAt(0)) + n.substring(1); }
    /** AnnotationBeanNameGenerator: decapitalised ClassUtils.getShortName (nested classes: Outer.Inner). */
    private static String beanName(Class<?> c) {
        Component k = c.getAnnotation(Component.class);
        if (k != null && !k.value().isEmpty()) return k.value();
        Service sv = c.getAnnotation(Service.class);
        if (sv != null && !sv.value().isEmpty()) return sv.value();
        Repository rp = c.getAnnotation(Repository.class);
        if (rp != null && !rp.value().isEmpty()) return rp.value();
        return dec(c.getName().substring(c.getPackageName().length() + 1).replace('$', '.'));
    }

    @Test void noTwoBeansShareANameAndNoBeanMethodShadowsAComponent() {
        Map<String, List<String>> names = new LinkedHashMap<>();
        for (Class<?> c : beans()) {
            names.computeIfAbsent(beanName(c), k -> new ArrayList<>()).add(c.getName());
            if (c.isAnnotationPresent(Configuration.class))
                for (Method m : c.getDeclaredMethods()) if (m.isAnnotationPresent(Bean.class)) names.computeIfAbsent(m.getName(), k -> new ArrayList<>()).add(c.getSimpleName() + "." + m.getName() + "()");
        }
        List<String> clashes = new ArrayList<>();
        names.forEach((k, v) -> { if (v.size() > 1) clashes.add(k + " <- " + v); });
        assertTrue(clashes.isEmpty(), "ConflictingBeanDefinitionException / BeanDefinitionOverrideException at start-up: " + clashes);
    }

    @Test void everyStereotypeHasOneUnambiguousConstructorForSpring() {
        List<String> bad = new ArrayList<>();
        for (Class<?> c : beans()) {
            int n = c.getDeclaredConstructors().length;
            boolean noArg = java.util.Arrays.stream(c.getDeclaredConstructors()).anyMatch(k -> k.getParameterCount() == 0);
            boolean autowired = java.util.Arrays.stream(c.getDeclaredConstructors()).anyMatch(k -> k.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class));
            // Spring: one constructor -> used; several -> only @Autowired one, else the no-arg one (so nothing is injected), else BeanInstantiationException
            if (n > 1 && !autowired) bad.add(c.getName() + " has " + n + " constructors and none is @Autowired" + (noArg ? " (the no-arg one would be used silently)" : ""));
        }
        assertTrue(bad.isEmpty(), bad.toString());
    }

    @Test void proxiedBeansCanBeSubclassedByCglib() {
        List<String> bad = new ArrayList<>();
        for (Class<?> c : MAIN) {
            if (c.isInterface() || c.isAnnotation() || c.isEnum()) continue;
            boolean txClass = c.isAnnotationPresent(Transactional.class);
            boolean txMethod = false;
            for (Method m : c.getDeclaredMethods()) {
                if (m.isSynthetic()) continue;
                if (m.isAnnotationPresent(Transactional.class)) {
                    txMethod = true;
                    int mod = m.getModifiers();
                    if (Modifier.isPrivate(mod)) bad.add(c.getSimpleName() + "." + m.getName() + " is private: @Transactional is ignored");
                    if (Modifier.isStatic(mod)) bad.add(c.getSimpleName() + "." + m.getName() + " is static: @Transactional is ignored");
                    if (Modifier.isFinal(mod)) bad.add(c.getSimpleName() + "." + m.getName() + " is final: cannot be advised");
                }
            }
            boolean proxied = stereotype(c) && (txClass || txMethod || c.isAnnotationPresent(RestController.class) || c.isAnnotationPresent(Repository.class) || c.isAnnotationPresent(Configuration.class));
            if (proxied && Modifier.isFinal(c.getModifiers())) bad.add(c.getName() + " is final but Spring proxies it (" + (txClass || txMethod ? "@Transactional" : c.isAnnotationPresent(RestController.class) ? "controller method security" : c.isAnnotationPresent(Repository.class) ? "@Repository exception translation" : "@Configuration") + ")");
            if (proxied) for (Method m : c.getDeclaredMethods()) {
                int mod = m.getModifiers();
                // CGLIB does not intercept final methods: they run on the proxy instance, whose fields are null (Objenesis), so the call fails with a NullPointerException
                if (Modifier.isFinal(mod) && !Modifier.isStatic(mod) && !Modifier.isPrivate(mod) && !m.isSynthetic()) bad.add(c.getSimpleName() + "." + m.getName() + " is final on a proxied bean: would run against null fields");
            }
            if (proxied && c.isMemberClass() && !Modifier.isStatic(c.getModifiers())) bad.add(c.getName() + " is a non-static inner class");
            if (proxied && c.getDeclaredConstructors().length > 0 && java.util.Arrays.stream(c.getDeclaredConstructors()).allMatch(k -> Modifier.isPrivate(k.getModifiers()))) bad.add(c.getName() + " has only private constructors");
            if (c.isAnnotationPresent(Configuration.class))
                for (Method m : c.getDeclaredMethods())
                    if (m.isAnnotationPresent(Bean.class) && (Modifier.isPrivate(m.getModifiers()) || (Modifier.isFinal(m.getModifiers()) && !Modifier.isStatic(m.getModifiers()))))
                        bad.add(c.getSimpleName() + "." + m.getName() + " is a private/final @Bean method in a proxied @Configuration");
        }
        assertTrue(bad.isEmpty(), bad.toString());
    }

    // ---- request mappings -------------------------------------------------------------------------------------------------------------

    record Handler(String http, String path, Method method, Class<?> controller) {
        String key() { return http + " " + path.replaceAll("\\{[^}/]+}", "{}"); }
    }

    private static String[] paths(Annotation a) {
        try { return (String[]) a.annotationType().getMethod("value").invoke(a); } catch (ReflectiveOperationException e) { return new String[0]; }
    }
    private static String join(String base, String sub) {
        String s = (base + "/" + sub).replaceAll("/+", "/");
        return s.length() > 1 && s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
    static List<Handler> handlers() {
        List<Handler> out = new ArrayList<>();
        for (Class<?> c : MAIN) {
            if (!c.isAnnotationPresent(RestController.class)) continue;
            RequestMapping cm = c.getAnnotation(RequestMapping.class);
            String[] bases = cm == null || cm.value().length == 0 ? new String[] {""} : cm.value();
            for (Method m : c.getDeclaredMethods()) {
                String http = null; String[] subs = null;
                if (m.isAnnotationPresent(GetMapping.class)) { http = "GET"; subs = m.getAnnotation(GetMapping.class).value(); }
                else if (m.isAnnotationPresent(PostMapping.class)) { http = "POST"; subs = m.getAnnotation(PostMapping.class).value(); }
                else if (m.isAnnotationPresent(PutMapping.class)) { http = "PUT"; subs = m.getAnnotation(PutMapping.class).value(); }
                else if (m.isAnnotationPresent(DeleteMapping.class)) { http = "DELETE"; subs = m.getAnnotation(DeleteMapping.class).value(); }
                if (http == null) continue;
                if (subs.length == 0) subs = new String[] {""};
                for (String b : bases) for (String s : subs) out.add(new Handler(http, join(b, s), m, c));
            }
        }
        return out;
    }

    @Test void noTwoHandlersMapTheSameMethodAndPath() {
        Map<String, List<String>> seen = new HashMap<>();
        for (Handler h : handlers()) seen.computeIfAbsent(h.key(), k -> new ArrayList<>()).add(h.controller().getSimpleName() + "." + h.method().getName());
        List<String> dup = new ArrayList<>();
        seen.forEach((k, v) -> { if (v.size() > 1) dup.add(k + " <- " + v); });
        assertTrue(dup.isEmpty(), "IllegalStateException: Ambiguous mapping at start-up: " + dup);
        assertTrue(seen.size() > 300, "handlers found: " + seen.size());
    }

    @Test void everyMappingIsAValidPathPattern() {
        // PathPatternParser (Spring 6): "**" and "{*x}" only as the LAST segment; "{" must close; a variable name appears once per pattern
        List<String> bad = new ArrayList<>();
        for (Handler h : handlers()) {
            String[] segs = h.path().split("/");
            Set<String> vars = new HashSet<>();
            for (int i = 0; i < segs.length; i++) {
                String s = segs[i];
                if ((s.equals("**") || s.startsWith("{*")) && i != segs.length - 1) bad.add(h.key() + ": '" + s + "' is not the last segment");
                if (s.contains("**") && !s.equals("**")) bad.add(h.key() + ": '**' inside a segment");
                if (s.chars().filter(ch -> ch == '{').count() != s.chars().filter(ch -> ch == '}').count()) bad.add(h.key() + ": unbalanced braces");
                Matcher m = Pattern.compile("\\{([^}:*]+)").matcher(s);
                while (m.find()) if (!vars.add(m.group(1))) bad.add(h.key() + ": variable " + m.group(1) + " twice");
            }
            if (!h.path().startsWith("/api/")) bad.add(h.key() + ": outside /api/ (nginx proxies only /api and the SPA routes would be shadowed)");
        }
        assertTrue(bad.isEmpty(), bad.toString());
    }

    @Test void pathVariablesAndRequestParametersBindByName() {
        List<String> bad = new ArrayList<>();
        for (Handler h : handlers()) {
            Set<String> inPath = new HashSet<>();
            Matcher m = Pattern.compile("\\{([^}:*]+)").matcher(h.path());
            while (m.find()) inPath.add(m.group(1));
            Set<String> bound = new HashSet<>();
            int bodies = 0;
            for (Parameter p : h.method().getParameters()) {
                PathVariable pv = p.getAnnotation(PathVariable.class);
                if (pv != null) {
                    String n = !pv.value().isEmpty() ? pv.value() : !pv.name().isEmpty() ? pv.name() : p.isNamePresent() ? p.getName() : null;
                    if (n == null) bad.add(h.key() + ": @PathVariable name unknown (compile with -parameters)");
                    else { bound.add(n); if (!inPath.contains(n)) bad.add(h.key() + ": @PathVariable '" + n + "' not in the path " + inPath); }
                }
                RequestParam rp = p.getAnnotation(RequestParam.class);
                if (rp != null && rp.value().isEmpty() && rp.name().isEmpty() && !p.isNamePresent()) bad.add(h.key() + ": @RequestParam name unknown (compile with -parameters)");
                RequestHeader rh = p.getAnnotation(RequestHeader.class);
                if (rh != null && rh.value().isEmpty() && rh.name().isEmpty() && !p.isNamePresent()) bad.add(h.key() + ": @RequestHeader name unknown");
                if (p.isAnnotationPresent(RequestBody.class)) bodies++;
                boolean annotated = pv != null || rp != null || rh != null || p.isAnnotationPresent(RequestBody.class);
                Class<?> t = p.getType();
                boolean servlet = t.getName().startsWith("jakarta.servlet.") || t == java.security.Principal.class;
                if (!annotated && !servlet) bad.add(h.key() + ": parameter " + p.getName() + " (" + t.getSimpleName() + ") has no binding annotation: Spring treats it as @ModelAttribute / a simple @RequestParam");
            }
            for (Parameter p : h.method().getParameters()) {
                Class<?> t = p.getType();
                boolean time = t == java.time.LocalDate.class || t == java.time.LocalDateTime.class || t == java.time.Instant.class || t == java.time.OffsetDateTime.class || t == java.time.LocalTime.class;
                boolean isBound = p.isAnnotationPresent(RequestParam.class) || p.isAnnotationPresent(PathVariable.class);
                // without @DateTimeFormat Spring parses with the locale's SHORT style (M/d/yy), so "2026-01-31" is a 400
                if (time && isBound && !p.isAnnotationPresent(org.springframework.format.annotation.DateTimeFormat.class)) bad.add(h.key() + ": " + t.getSimpleName() + " parameter " + p.getName() + " lacks @DateTimeFormat (ISO)");
            }
            if (bodies > 1) bad.add(h.key() + ": more than one @RequestBody");
            for (String v : inPath) if (!bound.contains(v)) bad.add(h.key() + ": path variable {" + v + "} is never bound");
            if (h.http().equals("GET") && bodies > 0) bad.add(h.key() + ": @RequestBody on GET");
        }
        assertTrue(bad.isEmpty(), bad.toString());
    }

    @Test void noAdviceDeclaresTheSameExceptionHandlerTwice() {
        List<String> bad = new ArrayList<>();
        for (Class<?> c : MAIN) {
            if (!c.isAnnotationPresent(RestControllerAdvice.class)) continue;
            Set<Class<?>> seen = new HashSet<>();
            for (Method m : c.getDeclaredMethods()) {
                ExceptionHandler eh = m.getAnnotation(ExceptionHandler.class);
                if (eh == null) continue;
                for (Class<?> t : eh.value()) if (!seen.add(t)) bad.add(c.getSimpleName() + ": two @ExceptionHandler methods for " + t.getSimpleName());
            }
        }
        assertTrue(bad.isEmpty(), "IllegalStateException: Ambiguous @ExceptionHandler method: " + bad);
    }

    // ---- configuration keys -----------------------------------------------------------------------------------------------------------

    /** Flattens src/main/resources/application.yml (maps only, no lists) into dotted keys. */
    static Map<String, String> yml() throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> stack = new ArrayList<>(); List<Integer> indents = new ArrayList<>();
        for (String raw : Files.readAllLines(Path.of("src/main/resources/application.yml"))) {
            String line = raw.replaceAll("\\s+#.*$", "");
            if (line.isBlank() || line.trim().startsWith("#")) continue;
            int ind = line.length() - line.stripLeading().length();
            while (!indents.isEmpty() && indents.get(indents.size() - 1) >= ind) { indents.remove(indents.size() - 1); stack.remove(stack.size() - 1); }
            String t = line.trim();
            int c = t.indexOf(':');
            String key = t.substring(0, c).trim(), val = t.substring(c + 1).trim();
            if (val.isEmpty()) { stack.add(key); indents.add(ind); }
            else out.put(String.join(".", stack) + (stack.isEmpty() ? "" : ".") + key, val);
        }
        return out;
    }

    @Test void everyValueKeyWithoutDefaultExistsInApplicationYmlAndDefaultsMatchTheirType() throws Exception {
        Map<String, String> y = yml();
        Pattern ph = Pattern.compile("\\$\\{([^:}]+)(?::(.*))?}");
        List<String> bad = new ArrayList<>();
        int checked = 0;
        for (Class<?> c : MAIN) {
            List<Parameter> params = new ArrayList<>();
            for (var k : c.getDeclaredConstructors()) params.addAll(java.util.Arrays.asList(k.getParameters()));
            for (Method m : c.getDeclaredMethods()) params.addAll(java.util.Arrays.asList(m.getParameters()));
            for (Parameter p : params) {
                Value v = p.getAnnotation(Value.class);
                if (v == null) continue;
                Matcher m = ph.matcher(v.value());
                if (!m.matches()) { bad.add(c.getSimpleName() + ": @Value(\"" + v.value() + "\") is not a plain ${key[:default]} placeholder"); continue; }
                checked++;
                String key = m.group(1), def = m.group(2);
                if (def == null && !y.containsKey(key)) bad.add(c.getSimpleName() + ": ${" + key + "} has no default and is not in application.yml");
                String eff = (def != null ? def : y.getOrDefault(key, "")).replaceAll("^\\$\\{[^:}]+:([^}]*)}$", "$1");   // nested ${ENV:default} -> default
                Class<?> t = p.getType();
                try {
                    if (t == int.class || t == Integer.class) Integer.parseInt(eff.isEmpty() ? "x" : eff);
                    else if (t == long.class || t == Long.class) Long.parseLong(eff.isEmpty() ? "x" : eff);
                    else if (t == boolean.class || t == Boolean.class) { if (!eff.equals("true") && !eff.equals("false")) throw new NumberFormatException(); }
                    else if (t != String.class && t != String[].class) bad.add(c.getSimpleName() + ": @Value type " + t.getSimpleName() + " is not one the harness checked");
                } catch (NumberFormatException e) { bad.add(c.getSimpleName() + ": ${" + key + "} default '" + eff + "' does not convert to " + t.getSimpleName()); }
            }
        }
        assertTrue(bad.isEmpty(), bad.toString());
        assertTrue(checked >= 20, "@Value parameters checked: " + checked);
    }

    @Test void applicationYmlParsesAsYamlWithoutDuplicateKeys() throws Exception {
        List<String> seen = new ArrayList<>(); Set<String> dups = new HashSet<>();
        for (String k : yml().keySet()) if (seen.contains(k)) dups.add(k); else seen.add(k);
        assertTrue(dups.isEmpty(), dups.toString());
        assertEquals("false", yml().get("spring.flyway.enabled"));   // migrations are run by app.DatabaseMigrations, never by Boot's Flyway auto-configuration (single history table)
    }

    // ---- JUnit's own rules for the project's test classes ---------------------------------------------------------------------------

    @Test void testMethodsFollowJUnitRules() throws Exception {
        Path root = Path.of(SpringContractTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> bad = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class") && !f.toString().contains("$")).sorted()::iterator) {
                Class<?> c = Class.forName(root.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", ""));
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.isAnnotationPresent(org.junit.jupiter.api.Test.class)) continue;
                    int mod = m.getModifiers();
                    if (Modifier.isPrivate(mod) || Modifier.isStatic(mod) || m.getReturnType() != void.class) bad.add(c.getSimpleName() + "." + m.getName() + " must be non-private, non-static and return void");
                    if (m.getParameterCount() != 0) bad.add(c.getSimpleName() + "." + m.getName() + " has parameters (JUnit needs a ParameterResolver)");
                }
            }
        }
        assertTrue(bad.isEmpty(), bad.toString());
    }
}
