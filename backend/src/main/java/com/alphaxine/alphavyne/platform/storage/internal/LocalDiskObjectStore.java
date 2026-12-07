package com.alphaxine.alphavyne.platform.storage.internal;

import com.alphaxine.alphavyne.platform.storage.api.ObjectKeys;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Files under a root directory (a persistent volume on-prem). Writes are atomic (temp file + move). With several replicas the directory must be a shared volume. */
public class LocalDiskObjectStore implements ObjectStore {
    private final Path root;

    public LocalDiskObjectStore(Path root) { this.root = root.toAbsolutePath().normalize(); }

    @Override public String backend() { return "local"; }

    private Path of(String key) {
        Path p = root.resolve(ObjectKeys.check(key)).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Invalid object key");
        return p;
    }

    @Override
    public void put(String key, byte[] data, String contentType) throws IOException {
        Path p = of(key);
        Files.createDirectories(p.getParent());
        Path tmp = Files.createTempFile(p.getParent(), ".put-", ".tmp");
        try { Files.write(tmp, data); Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        finally { Files.deleteIfExists(tmp); }
    }

    @Override public Optional<byte[]> get(String key) throws IOException { Path p = of(key); return Files.isRegularFile(p) ? Optional.of(Files.readAllBytes(p)) : Optional.empty(); }

    @Override public boolean exists(String key) { return Files.isRegularFile(of(key)); }

    @Override public boolean delete(String key) throws IOException { return Files.deleteIfExists(of(key)); }

    @Override
    public List<String> list(String prefix, int limit) throws IOException {
        String pre = ObjectKeys.checkPrefix(prefix);
        if (!Files.isDirectory(root)) return List.of();
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).map(p -> root.relativize(p).toString().replace('\\', '/')).filter(k -> !k.startsWith(".") && !k.contains("/.put-") && k.startsWith(pre))
                    .sorted().limit(Math.max(1, limit)).toList();
        }
    }
}
