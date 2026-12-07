package com.alphaxine.alphavyne.platform.migration.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.ChunkResult;
import com.alphaxine.alphavyne.platform.security.Principal;
import org.springframework.stereotype.Service;

/**
 * Drives a commit: mode ALL is one call of {@link MigrationService#commitChunk} (one transaction for the whole batch); mode CHUNK is a loop of such calls (one
 * transaction per chunk, resumable: rows already committed are never touched again). This bean is deliberately NOT transactional and separate from
 * MigrationService, so that every chunk passes the transaction proxy. If a chunk fails, its transaction has rolled back; the reason is recorded outside of it.
 */
@Service
public class ImportRunner {
    private final MigrationService service;

    public ImportRunner(MigrationService service) { this.service = service; }

    public BatchView commit(long id, String mode, int chunkSize, Principal by) {
        String m = mode == null || mode.isBlank() ? MigrationService.MODE_ALL : mode.trim().toUpperCase(java.util.Locale.ROOT);
        int size = chunkSize <= 0 ? 500 : chunkSize;
        try {
            if (MigrationService.MODE_ALL.equals(m)) return service.commitChunk(id, m, Integer.MAX_VALUE, by).batch();
            ChunkResult r;
            do { r = service.commitChunk(id, m, size, by); } while (!r.done());
            return r.batch();
        } catch (PlatformException e) {
            noteFailure(id, e.getMessage(), by, e);
            throw e;
        } catch (RuntimeException e) {
            noteFailure(id, String.valueOf(e), by, e);
            throw e;
        }
    }

    private void noteFailure(long id, String message, Principal by, RuntimeException cause) {
        // a 409 for a batch in the wrong state, or a missing permission, did not touch the batch: do not overwrite its status
        if (cause instanceof PlatformException p && (p.status() == 403 || p.status() == 404 || p.status() == 400)) return;
        if (cause instanceof PlatformException p && p.status() == 409 && message != null && message.startsWith("Batch ")) return;
        try { service.recordFailure(id, message, by); } catch (RuntimeException ignored) { /* the original failure is the one to report */ }
    }
}
