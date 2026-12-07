package com.alphaxine.alphavyne.platform.secrets.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Mounted secret files. A relative name is resolved under the secrets directory and may not leave it; an absolute path is taken as given (operator-controlled configuration only). */
@Component
public class FileBackend implements SecretBackend {
    private final Path dir;

    public FileBackend(@Value("${alphavyne.secrets.file-dir:/run/secrets}") String dir) { this.dir = Path.of(dir).toAbsolutePath().normalize(); }

    @Override public String scheme() { return "file"; }

    @Override public Optional<String> fetch(String name) throws IOException {
        boolean abs = Path.of(name).isAbsolute();
        Path p = (abs ? Path.of(name) : dir.resolve(name)).normalize();
        if (!abs && !p.startsWith(dir)) return Optional.empty();
        if (!Files.isRegularFile(p)) return Optional.empty();
        String v = Files.readString(p, StandardCharsets.UTF_8).replaceAll("[\\r\\n]+$", "");
        return v.isEmpty() ? Optional.empty() : Optional.of(v);
    }
}
