package com.alphaxine.alphavyne.platform.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore;
import com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class BlobStoreTest {
    @Test void contentAddressedStoreDeduplicatesAndVerifiesHashOnRead() throws Exception {
        Path root = Files.createTempDirectory("avb-blobs");
        ObjectBlobStore b = new ObjectBlobStore(new LocalDiskObjectStore(root), 1000);
        byte[] data = "drawing rev A".getBytes(StandardCharsets.UTF_8);
        String h = b.put(data, "text/plain");
        assertEquals(64, h.length());
        assertEquals(h, b.put(data, "text/plain"), "same content, same id");
        assertTrue(b.exists(h));
        assertThrows(IllegalArgumentException.class, () -> b.put(new byte[1001], null), "size limit");
        assertThrows(IllegalArgumentException.class, () -> b.put(new byte[0], null), "empty file");
        assertTrue(java.util.Arrays.equals(data, b.get(h).orElseThrow()));
        assertTrue(b.get("0".repeat(64)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> b.get("../etc/passwd"));
        Files.writeString(root.resolve("blobs").resolve(h.substring(0, 2)).resolve(h), "tampered");
        assertThrows(IOException.class, () -> b.get(h), "a changed file is detected");
    }
}
