package com.alphaxine.alphavyne.platform.architecture;

import com.alphaxine.alphavyne.AlphaVyneApplication;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Finds the compiled application classes (target/classes under Maven, the stub-harness output otherwise). */
final class ClassIndex {
    private ClassIndex() {}

    static List<Class<?>> applicationClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        Path root = Path.of(AlphaVyneApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(root)) throw new IllegalStateException("Expected a class directory, got " + root);
        List<Class<?>> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class")).sorted()::iterator) {
                String name = root.relativize(p).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.class$", "");
                if (!name.startsWith("com.alphaxine.alphavyne.")) continue;
                out.add(Class.forName(name, false, AlphaVyneApplication.class.getClassLoader()));
            }
        }
        return out;
    }
}
