package harness;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Wave 6. Jackson (Spring MVC's message converter) is not in the offline build, and the harness server writes JSON with its own reflection code.
 * What this test pins down statically, for every type a REST handler returns or accepts as @RequestBody (walked through generics and record components):
 *  - a class that is not a record must expose bean getters or public fields, otherwise Jackson fails with "No serializer found ... no properties
 *    discovered" (FAIL_ON_EMPTY_BEANS is on in Spring Boot) and the client gets a 500;
 *  - a record must not carry extra public get*()/is*() methods, which Jackson 2.15+ would serialise as additional properties (and call);
 *  - request bodies must be deserialisable: records, Map, List, or a class with a no-arg constructor; never an interface/abstract class.
 */
class JacksonContractTest {
    private static boolean jdk(Class<?> c) { return c.isPrimitive() || c.isArray() || c.getName().startsWith("java.") || c.getName().startsWith("javax."); }

    private static void walk(Type t, Set<Class<?>> out, Set<String> seen) {
        if (t instanceof Class<?> c) {
            if (c.isArray()) { walk(c.getComponentType(), out, seen); return; }
            if (jdk(c) || !seen.add(c.getName())) return;
            out.add(c);
            if (c.isRecord()) for (RecordComponent rc : c.getRecordComponents()) walk(rc.getGenericType(), out, seen);
            else for (var f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) walk(f.getGenericType(), out, seen);
        } else if (t instanceof ParameterizedType p) {
            walk(p.getRawType(), out, seen);
            for (Type a : p.getActualTypeArguments()) walk(a, out, seen);
        } else if (t instanceof WildcardType w) {
            for (Type a : w.getUpperBounds()) walk(a, out, seen);
        }
    }

    @Test void everyTypeAHandlerReturnsOrAcceptsIsJacksonCompatible() {
        Set<Class<?>> out = new HashSet<>(), in = new HashSet<>();
        Set<String> seenOut = new HashSet<>(), seenIn = new HashSet<>();
        for (SpringContractTest.Handler h : SpringContractTest.handlers()) {
            walk(h.method().getGenericReturnType(), out, seenOut);
            Type[] gts = h.method().getGenericParameterTypes();
            var ps = h.method().getParameters();
            for (int i = 0; i < ps.length; i++) if (ps[i].isAnnotationPresent(RequestBody.class)) walk(gts[i], in, seenIn);
        }
        List<String> bad = new ArrayList<>();
        for (Class<?> c : out) {
            if (c.isEnum() || c.isInterface() || Modifier.isAbstract(c.getModifiers())) continue;   // interfaces/abstract: runtime type decides
            if (c.isRecord()) {
                Set<String> comps = new HashSet<>();
                for (RecordComponent rc : c.getRecordComponents()) comps.add(rc.getName());
                for (Method m : c.getDeclaredMethods()) {
                    if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 0 || m.isSynthetic()) continue;
                    String n = m.getName();
                    boolean getter = (n.startsWith("get") && n.length() > 3 && Character.isUpperCase(n.charAt(3))) || (n.startsWith("is") && n.length() > 2 && Character.isUpperCase(n.charAt(2)) && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class));
                    if (getter && !comps.contains(n)) bad.add("record " + c.getName() + "." + n + "() would be serialised by Jackson as an extra property");
                }
                continue;
            }
            boolean props = false;
            for (Method m : c.getMethods()) {
                String n = m.getName();
                if (m.getDeclaringClass() == Object.class || m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())) continue;
                if ((n.startsWith("get") && n.length() > 3) || (n.startsWith("is") && n.length() > 2 && (m.getReturnType() == boolean.class))) props = true;
            }
            for (var f : c.getFields()) if (!Modifier.isStatic(f.getModifiers())) props = true;
            if (!props) bad.add("class " + c.getName() + " has no getters or public fields: Jackson fails with 'No serializer found' (FAIL_ON_EMPTY_BEANS)");
        }
        for (Class<?> c : in) {
            if (c.isEnum()) continue;
            if (c.isInterface() || Modifier.isAbstract(c.getModifiers())) { bad.add("@RequestBody type " + c.getName() + " is abstract: Jackson cannot instantiate it"); continue; }
            boolean noArg = java.util.Arrays.stream(c.getDeclaredConstructors()).anyMatch(k -> k.getParameterCount() == 0);
            if (!c.isRecord() && !noArg) bad.add("@RequestBody class " + c.getName() + " has no no-arg constructor (Jackson needs one, or a @JsonCreator)");
        }
        assertTrue(bad.isEmpty(), bad.toString());
        assertTrue(out.size() + in.size() >= 5, "types seen out=" + out.size() + " in=" + in.size());
    }
}
