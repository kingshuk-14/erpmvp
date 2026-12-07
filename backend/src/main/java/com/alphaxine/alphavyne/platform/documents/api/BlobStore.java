package com.alphaxine.alphavyne.platform.documents.api;

import java.io.IOException;
import java.util.Optional;

/**
 * Content-addressed file storage for attachments and the PLM vault, on whatever object-store backend is configured (local disk, S3/MinIO, GCS).
 * The key is the SHA-256 of the content, so identical files are stored once and a read always verifies the hash (the backend is not trusted for integrity).
 * Callers keep the returned hash in their own record.
 */
public interface BlobStore {
    /** @return the lower-case hex SHA-256 of {@code data} (the blob's id). */
    String put(byte[] data, String contentType) throws IOException;

    /** @return the content, or empty if absent; throws {@link IOException} if the stored bytes no longer match the hash. */
    Optional<byte[]> get(String sha256) throws IOException;

    boolean exists(String sha256) throws IOException;
}
