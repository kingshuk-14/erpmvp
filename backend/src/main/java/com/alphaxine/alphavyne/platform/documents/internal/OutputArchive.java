package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.BlobStore;
import com.alphaxine.alphavyne.platform.documents.api.OutputArchiveApi;
import java.io.IOException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Archive of issued output on the content-addressed blob store (PLATFORM-057). Records are append-only; there is no update or delete. No cold storage and no retention period: nothing is ever removed here. */
@Service
public class OutputArchive implements OutputArchiveApi {
    public static final String KIND = "ARCHIVE_ITEM";
    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Z0-9_]{1,30}"), REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 ._/()-]{0,79}");
    private final RecordStores stores;
    private final BlobStore blobs;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public OutputArchive(RecordStores stores, BlobStore blobs, ConfigApi config, AuditLog audit, Clock clock) { this.stores = stores; this.blobs = blobs; this.config = config; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of(DmsService.MODULE); }

    @Override public boolean enabled() { return config.bool(DocumentsConfigKeys.ARCHIVE_ENABLED, "*"); }

    private static Item item(Doc d) {
        return new Item(d.number(), Data.str(d.data(), "outputType"), Data.str(d.data(), "ref"), Data.lng(d.data(), "version"), Data.str(d.data(), "sha256"), Data.lng(d.data(), "size"),
                Data.str(d.data(), "filename"), Data.str(d.data(), "contentType"), d.createdBy(), d.createdAt() == null ? null : d.createdAt().toString());
    }

    @Override @Transactional(readOnly = true)
    public List<Item> list(String outputType, String ref) {
        List<Item> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(KIND).data("key", outputType + "|" + ref).limit(5000))) out.add(item(d));
        out.sort(Comparator.comparingLong(Item::version));
        return out;
    }

    @Override @Transactional(readOnly = true)
    public Optional<Item> latest(String outputType, String ref) {
        List<Item> all = list(outputType, ref);
        return all.isEmpty() ? Optional.empty() : Optional.of(all.get(all.size() - 1));
    }

    /** Newest archived items of all kinds, optionally for one output type, for the admin screen. */
    @Transactional(readOnly = true)
    public List<Item> recent(String outputType, int limit) {
        List<Item> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(KIND).limit(Math.max(1, Math.min(limit, 1000)));
        if (outputType != null && !outputType.isBlank()) q = q.data("outputType", outputType.trim());
        for (Doc d : store().list(q)) out.add(item(d));
        out.sort(Comparator.comparing(Item::archivedAt, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        return out;
    }

    @Override @Transactional
    public Item archive(String outputType, String ref, String filename, String contentType, byte[] data, String by) {
        if (!enabled()) throw new PlatformException.Conflict("The archive of issued output is switched off (documents.archive.enabled).");
        if (outputType == null || !TYPE.matcher(outputType).matches()) throw new PlatformException.Invalid("The output type is capital letters, digits and underscore.");
        if (ref == null || !REF.matcher(ref).matches()) throw new PlatformException.Invalid("The reference is 1 to 80 letters, digits or . _ / ( ) -.");
        if (data == null || data.length == 0) throw new PlatformException.Invalid("There is nothing to archive.");
        long max = config.number(DocumentsConfigKeys.ARCHIVE_MAX_BYTES, "*");
        if (max > 0 && data.length > max) throw new PlatformException.Invalid("The file is larger than the archive allows (" + max + " bytes).");
        String sha;
        try { sha = blobs.put(data, contentType == null || contentType.isBlank() ? "application/pdf" : contentType); }
        catch (IOException e) { throw new PlatformException.Conflict("The file could not be stored: " + e.getMessage()); }
        List<Item> existing = list(outputType, ref);
        if (!existing.isEmpty() && existing.get(existing.size() - 1).sha256().equals(sha)) return existing.get(existing.size() - 1);
        long version = existing.size() + 1L;
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        String fn = filename == null || filename.isBlank() ? outputType.toLowerCase() + "-" + version : filename.replaceAll("[^A-Za-z0-9._-]", "_");
        Doc d = store().insert(new Doc(0, KIND, outputType + "/" + ref + "#" + version, null, "ARCHIVED", null, null, null, 0,
                Data.mapOf("key", outputType + "|" + ref, "outputType", outputType, "ref", ref, "version", version, "sha256", sha, "size", (long) data.length, "filename", fn, "contentType", contentType == null || contentType.isBlank() ? "application/pdf" : contentType),
                by, at, by, at, 0));
        audit.record(AuditEvent.of(by, DmsService.MODULE, "OUTPUT_ARCHIVED", "archive_item", d.number()).withDetail(data.length + " bytes, " + sha.substring(0, 12)));
        return item(d);
    }

    @Override @Transactional(readOnly = true)
    public byte[] content(String number) {
        Doc d = store().find(KIND, number).orElseThrow(() -> new PlatformException.NotFound("No archived item " + number + "."));
        try {
            byte[] b = blobs.get(Data.str(d.data(), "sha256")).orElseThrow(() -> new PlatformException.NotFound("The stored file is missing."));
            if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)).equals(Data.str(d.data(), "sha256"))) throw new PlatformException.Conflict("The archived file no longer matches its recorded hash.");
            return b;
        } catch (IOException e) { throw new PlatformException.Conflict("The archived file failed its integrity check: " + e.getMessage()); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Integrity check of one item: true when the stored bytes still hash to the recorded value. */
    @Transactional(readOnly = true)
    public boolean verify(String number) {
        try { content(number); return true; } catch (PlatformException.Conflict | PlatformException.NotFound e) { if (e instanceof PlatformException.NotFound && e.getMessage().startsWith("No archived item")) throw e; return false; }
    }
}
