package com.alphaxine.alphavyne.platform.storage.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Where uploaded files and blobs live: local disk, an S3-compatible service (AWS S3, MinIO, Ceph, ...) or Google Cloud Storage, selected by
 * configuration (alphavyne.storage.backend = local | s3 | gcs). Keys are validated by {@link ObjectKeys}. Callers store a content hash in the
 * database and verify it on read; the store is not trusted for integrity.
 */
public interface ObjectStore {
    /** "local", "s3" or "gcs". */
    String backend();

    void put(String key, byte[] data, String contentType) throws IOException;

    Optional<byte[]> get(String key) throws IOException;

    boolean exists(String key) throws IOException;

    /** @return true if an object was removed. */
    boolean delete(String key) throws IOException;

    /** Keys starting with the prefix, sorted, at most {@code limit}. */
    List<String> list(String prefix, int limit) throws IOException;
}
