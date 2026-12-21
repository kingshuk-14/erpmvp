package harness;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Minimal JUnit 5 stand-in: runs every @Test method on a fresh instance, honouring @BeforeEach. */
public final class MiniJunit {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        String filter = args.length > 1 ? args[1] : "";
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class") && !f.toString().contains("$")).sorted()::iterator) {
                String name = dir.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", "");
                if (!name.contains(filter)) continue;
                Class<?> c = Class.forName(name);
                if (java.util.Arrays.stream(c.getDeclaredMethods()).anyMatch(m -> m.isAnnotationPresent(Test.class))) classes.add(c);
            }
        }
        classes.sort(Comparator.comparing(Class::getName));
        int pass = 0, fail = 0;
        List<String> failures = new ArrayList<>();
        for (Class<?> c : classes) {
            int cp = 0, cf = 0;
            for (Method m : c.getDeclaredMethods()) {
                if (!m.isAnnotationPresent(Test.class)) continue;
                try {
                    var ctor = c.getDeclaredConstructor();
                    ctor.setAccessible(true);
                    Object inst = ctor.newInstance();
                    for (Method b : c.getDeclaredMethods()) if (b.isAnnotationPresent(BeforeEach.class)) { b.setAccessible(true); b.invoke(inst); }
                    m.setAccessible(true);
                    m.invoke(inst);
                    cp++;
                } catch (InvocationTargetException e) {
                    cf++;
                    failures.add(c.getSimpleName() + "." + m.getName() + ": " + e.getCause());
                    if (System.getenv("TRACE") != null) e.getCause().printStackTrace();
                } catch (ReflectiveOperationException e) {
                    cf++;
                    failures.add(c.getSimpleName() + "." + m.getName() + ": " + e);
                }
            }
            System.out.printf("%-48s passed %3d  failed %d%n", c.getSimpleName(), cp, cf);
            pass += cp; fail += cf;
        }
        failures.forEach(f -> System.out.println("FAIL " + f));
        System.out.printf("%nTOTAL passed=%d failed=%d classes=%d%n", pass, fail, classes.size());
        System.exit(fail == 0 ? 0 : 1);
    }
}
