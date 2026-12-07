package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.documents.api.BlobStore;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ObjectBlobStore implements BlobStore {
    private final ObjectStore objects;
    private final long maxBytes;

    public ObjectBlobStore(ObjectStore objects, @Value("${alphavyne.storage.max-bytes:26214400}") long maxBytes) { this.objects = objects; this.maxBytes = maxBytes; }

    static String sha(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String key(String sha) {
        if (sha == null || !sha.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Not a SHA-256 hex digest");
        return "blobs/" + sha.substring(0, 2) + "/" + sha;
    }

    @Override
    public String put(byte[] data, String contentType) throws IOException {
        if (data == null || data.length == 0) throw new IllegalArgumentException("An empty file cannot be stored");
        if (data.length > maxBytes) throw new IllegalArgumentException("The file is larger than the allowed " + maxBytes + " bytes");
        String h = sha(data);
        if (!objects.exists(key(h))) objects.put(key(h), data, contentType);
        return h;
    }

    @Override
    public Optional<byte[]> get(String sha256) throws IOException {
        Optional<byte[]> d = objects.get(key(sha256));
        if (d.isPresent() && !sha(d.get()).equals(sha256)) throw new IOException("Stored blob " + sha256 + " does not match its hash");
        return d;
    }

    @Override public boolean exists(String sha256) throws IOException { return objects.exists(key(sha256)); }
}
