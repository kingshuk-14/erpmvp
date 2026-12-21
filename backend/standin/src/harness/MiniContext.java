package harness;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * A tiny reflection-based dependency-injection container that mimics the part of Spring used here: stereotype
 * classes, @Configuration/@Bean methods, constructor injection by type, List<T> injection and @Value("${k:default}").
 * It exists to check the real wiring graph (missing / ambiguous / circular beans) without Spring on the class path.
 */
public final class MiniContext {
    static final class Def {
        final Class<?> type; final Supplier<Object> factory; Object instance; boolean creating; final String label;
        Def(Class<?> type, Supplier<Object> factory, String label) { this.type = type; this.factory = factory; this.label = label; }
    }

    private final List<Def> defs = new ArrayList<>();
    private final Map<String, String> props;

    public MiniContext(Map<String, String> props) { this.props = props; }

    public void scan(Path classesDir, Predicate<Class<?>> include) throws IOException, ClassNotFoundException {
        try (Stream<Path> s = Files.walk(classesDir)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class")).sorted()::iterator) {
                String name = classesDir.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", "");
                Class<?> c = Class.forName(name);
                if (c.isInterface() || c.isEnum() || c.isRecord() || Modifier.isAbstract(c.getModifiers()) || c.isAnonymousClass()) continue;
                if (!isStereotype(c) || !include.test(c)) continue;
                addClass(c);
            }
        }
    }

    private static boolean isStereotype(Class<?> c) {
        return c.isAnnotationPresent(Component.class) || c.isAnnotationPresent(Service.class) || c.isAnnotationPresent(Repository.class)
                || c.isAnnotationPresent(RestController.class) || c.isAnnotationPresent(RestControllerAdvice.class)
                || c.isAnnotationPresent(Configuration.class);
    }

    public void addClass(Class<?> c) {
        Def real = new Def(c, () -> construct(c), c.getSimpleName());
        defs.add(real);
        if (c.isAnnotationPresent(Configuration.class)) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.isAnnotationPresent(Bean.class)) continue;
                defs.add(new Def(m.getReturnType(), () -> {
                    try {
                        m.setAccessible(true);
                        return m.invoke(get(c), resolveArgs(m.getParameters(), m.getGenericParameterTypes(), m.getName()));
                    } catch (ReflectiveOperationException e) { throw new IllegalStateException("@Bean " + m.getName() + ": " + e, e); }
                }, c.getSimpleName() + "." + m.getName() + "()"));
            }
        }
    }

    public void addInstance(Object o) { Def d = new Def(o.getClass(), () -> o, o.getClass().getSimpleName()); d.instance = o; defs.add(d); }

    private Object construct(Class<?> c) {
        Constructor<?>[] cs = c.getDeclaredConstructors();
        // Spring: the constructor marked @Autowired; otherwise the only one. The stand-in takes the widest one when none is marked (getDeclaredConstructors has no defined order, so a tie between equally wide constructors must be broken by the annotation).
        Constructor<?> k = java.util.Arrays.stream(cs).filter(x -> x.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class)).findFirst()
                .orElseGet(() -> java.util.Arrays.stream(cs).max(Comparator.comparingInt(Constructor::getParameterCount)).orElseThrow());
        try {
            k.setAccessible(true);
            return k.newInstance(resolveArgs(k.getParameters(), k.getGenericParameterTypes(), c.getSimpleName()));
        } catch (ReflectiveOperationException e) {
            Throwable t = e instanceof java.lang.reflect.InvocationTargetException ite ? ite.getCause() : e;
            throw new IllegalStateException("Cannot construct " + c.getName() + ": " + t, t);
        }
    }

    private Object[] resolveArgs(java.lang.reflect.Parameter[] ps, Type[] gts, String owner) {
        Object[] out = new Object[ps.length];
        for (int i = 0; i < ps.length; i++) {
            Value v = ps[i].getAnnotation(Value.class);
            if (v != null) { out[i] = coerce(resolveValue(v.value()), ps[i].getType()); continue; }
            Class<?> t = ps[i].getType();
            if (List.class.isAssignableFrom(t) && gts[i] instanceof ParameterizedType pt) {
                Class<?> el = (Class<?>) pt.getActualTypeArguments()[0];
                List<Object> list = new ArrayList<>();
                for (Def d : defs) if (el.isAssignableFrom(d.type)) list.add(instance(d));
                if (list.isEmpty()) throw new IllegalStateException("No beans of type " + el.getSimpleName() + " for List parameter of " + owner);
                out[i] = list;
            } else if (ps[i].isAnnotationPresent(org.springframework.context.annotation.Lazy.class) && t.isInterface()) {
                // like Spring's @Lazy on an injection point: a proxy that looks the bean up on first use (breaks a construction cycle)
                final Class<?> lt = t;
                out[i] = java.lang.reflect.Proxy.newProxyInstance(t.getClassLoader(), new Class<?>[] {t}, (proxy, method, args) -> {
                    try { return method.invoke(get(lt), args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
                });
            } else {
                out[i] = get(t);
            }
        }
        return out;
    }

    private String resolveValue(String expr) {
        if (!expr.startsWith("${") || !expr.endsWith("}")) return expr;
        String inner = expr.substring(2, expr.length() - 1);
        int c = inner.indexOf(':');
        String key = c < 0 ? inner : inner.substring(0, c);
        String def = c < 0 ? null : inner.substring(c + 1);
        String v = props.get(key);
        if (v != null) return v;
        if (def != null) return def;
        throw new IllegalStateException("Missing property " + key);
    }

    private static Object coerce(String s, Class<?> t) {
        if (t == String.class) return s;
        if (t == int.class || t == Integer.class) return Integer.parseInt(s);
        if (t == long.class || t == Long.class) return Long.parseLong(s);
        if (t == boolean.class || t == Boolean.class) return Boolean.parseBoolean(s);
        if (t == String[].class) return s.split(",");
        throw new IllegalStateException("Cannot coerce @Value to " + t);
    }

    private Object instance(Def d) {
        if (d.instance != null) return d.instance;
        if (d.creating) throw new IllegalStateException("Circular dependency at " + d.label);
        d.creating = true;
        try { d.instance = d.factory.get(); } finally { d.creating = false; }
        return d.instance;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Class<T> type) {
        List<Def> m = new ArrayList<>();
        for (Def d : defs) if (type.isAssignableFrom(d.type)) m.add(d);
        if (m.isEmpty()) throw new IllegalStateException("No bean of type " + type.getName());
        if (m.size() > 1) throw new IllegalStateException("Ambiguous beans for " + type.getName() + ": " + m.stream().map(x -> x.label).toList());
        return (T) instance(m.get(0));
    }

    @SuppressWarnings("unchecked")
    public <T> List<T> all(Class<T> type) {
        List<T> out = new ArrayList<>();
        for (Def d : defs) if (type.isAssignableFrom(d.type)) out.add((T) instance(d));
        return out;
    }

    /** Instantiates every definition (surfaces wiring errors even for beans nobody asks for). */
    public int refresh() { for (Def d : defs) instance(d); return defs.size(); }

    /** Runs ApplicationRunner beans in @Order sequence (default = last), like Spring Boot. */
    public void runRunners() throws Exception {
        List<ApplicationRunner> rs = new ArrayList<>(all(ApplicationRunner.class));
        rs.sort(Comparator.comparingInt(r -> { Order o = r.getClass().getAnnotation(Order.class); return o == null ? Integer.MAX_VALUE : o.value(); }));
        for (ApplicationRunner r : rs) r.run(null);
    }
}
