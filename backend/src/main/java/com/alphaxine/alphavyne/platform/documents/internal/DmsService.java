package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentApi;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.documents.api.BlobStore;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.documents.api.UploadScanner;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Document store (PLATFORM-096) and file attachments on other modules' objects. Folders form a tree (a folder's number is its path); a document has numbered versions, every version
 * keeps its content in the object store under its SHA-256 and is never overwritten or deleted by this class (a removed document is only marked). A document can be checked out so that nobody
 * else adds a version meanwhile. A folder may demand an extra permission for reading and writing (inherited by its sub-folders). Off until documents.dms.enabled.
 */
@Service
public class DmsService implements AttachmentApi {
    public static final String MODULE = "documents", FOLDER = "DMS_FOLDER", DOC = "DMS_DOC", VERSION = "DMS_VERSION";
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 _.()&-]{0,39}");
    private static final Pattern PERMISSION = Pattern.compile("[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*");
    private final RecordStores stores;
    private final BlobStore blobs;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<AttachmentGuard> guards;
    private final List<UploadScanner> scanners;

    public DmsService(RecordStores stores, BlobStore blobs, ConfigApi config, AuditLog audit, Clock clock, List<AttachmentGuard> guards, List<UploadScanner> scanners) {
        this.stores = stores; this.blobs = blobs; this.config = config; this.audit = audit; this.clock = clock; this.guards = guards; this.scanners = scanners;
    }

    private RecordStore store() { return stores.of(MODULE); }
    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    public boolean enabled() { return config.bool(DocumentsConfigKeys.DMS_ENABLED, "*"); }

    private void requireOn() { if (!enabled()) throw new PlatformException.Conflict("The document store is switched off (documents.dms.enabled)."); }

    // ---- folders ------------------------------------------------------------------------------------------------------------------

    private Doc folder(String path) {
        return store().find(FOLDER, path).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("No folder " + path + "."));
    }

    /** The extra permissions demanded by this folder and its parents. */
    private List<String> demanded(String path) {
        List<String> out = new ArrayList<>();
        String p = path;
        int guard = 0;
        while (p != null && !p.isEmpty() && guard++ < 20) {
            Doc f = store().find(FOLDER, p).orElse(null);
            if (f == null) break;
            String perm = Data.str(f.data(), "accessPermission");
            if (perm != null && !perm.isBlank()) out.add(perm);
            p = Data.str(f.data(), "parent");
        }
        return out;
    }

    private boolean mayUse(String path, Principal by) {
        if (by.has(DocumentPermissions.DMS_MANAGE)) return true;
        for (String perm : demanded(path)) if (!by.has(perm)) return false;
        return true;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> folders(Principal by) {
        requireOn();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(FOLDER).status("ACTIVE").limit(5000))) {
            if (!mayUse(d.number(), by)) continue;
            out.add(Data.mapOf("path", d.number(), "name", Data.str(d.data(), "name"), "parent", Data.str(d.data(), "parent"), "accessPermission", Data.str(d.data(), "accessPermission"),
                    "description", Data.str(d.data(), "description")));
        }
        out.sort(Comparator.comparing(m -> (String) m.get("path")));
        return out;
    }

    @Transactional
    public Map<String, Object> createFolder(String parent, String name, String accessPermission, String description, Principal by) {
        requireOn();
        if (name == null || !SEGMENT.matcher(name.trim()).matches()) throw new PlatformException.Invalid("A folder name is 1 to 40 letters, digits, spaces or _ . ( ) & -, starting with a letter or digit.");
        String n = name.trim();
        if (accessPermission != null && !accessPermission.isBlank() && !PERMISSION.matcher(accessPermission).matches()) throw new PlatformException.Invalid("The access permission must look like module.object.action.");
        String par = parent == null || parent.isBlank() ? "" : parent;
        if (!par.isEmpty()) {
            folder(par);
            if (par.split("/").length >= 8) throw new PlatformException.Invalid("Folders may be nested at most 8 levels deep.");
        }
        String path = par.isEmpty() ? n : par + "/" + n;
        Instant at = now();
        store().insert(new Doc(0, FOLDER, path, null, "ACTIVE", null, null, null, 0, Data.mapOf("name", n, "parent", par, "accessPermission", accessPermission == null ? "" : accessPermission.trim(), "description", description == null ? "" : description),
                by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_FOLDER_CREATED", "dms_folder", path));
        return Data.mapOf("path", path, "name", n, "parent", par);
    }

    @Transactional
    public void removeFolder(String path, Principal by) {
        requireOn();
        Doc f = store().findForUpdate(FOLDER, path).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("No folder " + path + "."));
        boolean hasChild = store().list(RecordStore.Query.of(FOLDER).status("ACTIVE").data("parent", path).limit(1)).size() > 0;
        boolean hasDocs = store().list(RecordStore.Query.of(DOC).status("ACTIVE").data("folder", path).limit(1)).size() > 0;
        if (hasChild || hasDocs) throw new PlatformException.Conflict("The folder is not empty; move or remove its documents and sub-folders first.");
        store().update(new Doc(f.id(), FOLDER, f.number(), null, "REMOVED", null, null, null, 0, f.data(), f.createdBy(), f.createdAt(), by.username(), now(), f.version()));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_FOLDER_REMOVED", "dms_folder", path));
    }

    // ---- documents ---------------------------------------------------------------------------------------------------------------

    private static String ext(String filename) {
        int i = filename.lastIndexOf('.');
        return i < 0 ? "" : filename.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private static String cleanName(String filename) {
        if (filename == null || filename.isBlank()) throw new PlatformException.Invalid("A file name is required.");
        String f = filename.replace('\\', '/');
        f = f.substring(f.lastIndexOf('/') + 1).trim();
        if (f.isEmpty() || f.length() > 120 || f.chars().anyMatch(c -> c < 32)) throw new PlatformException.Invalid("The file name is empty, longer than 120 characters or has control characters.");
        return f;
    }

    private void checkContent(String filename, String contentType, byte[] data) {
        if (data == null || data.length == 0) throw new PlatformException.Invalid("The file is empty.");
        long max = config.number(DocumentsConfigKeys.MAX_BYTES, "*");
        if (max > 0 && data.length > max) throw new PlatformException.Invalid("The file is larger than the allowed " + max + " bytes.");
        if (config.stringList(DocumentsConfigKeys.BLOCKED, "*").contains(ext(filename))) throw new PlatformException.Invalid("Files of type ." + ext(filename) + " are not accepted.");
        List<String> allowed = config.stringList(DocumentsConfigKeys.ALLOWED_TYPES, "*");
        if (!allowed.isEmpty() && (contentType == null || !allowed.contains(contentType.toLowerCase(Locale.ROOT)))) throw new PlatformException.Invalid("Files of content type " + contentType + " are not accepted.");
        if (config.bool(DocumentsConfigKeys.SCAN_REQUIRED, "*")) {
            if (scanners.isEmpty() || scanners.stream().allMatch(x -> x instanceof UnavailableScanner)) throw new PlatformException.Conflict("Uploads need a malware scan (documents.upload.scan_required) and no scanner is installed; nothing was stored.");
            for (UploadScanner s : scanners) {
                String r = s.scan(filename, contentType, data);
                if (r != null) throw new PlatformException.Invalid("The file was refused by the malware scan: " + r);
            }
        }
    }

    private Doc doc(String number) {
        return store().find(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
    }

    private Map<String, Object> view(Doc d) {
        Map<String, Object> m = Data.mapOf("number", d.number(), "name", Data.str(d.data(), "name"), "folder", Data.str(d.data(), "folder"), "status", d.status(), "version", Data.lng(d.data(), "currentVersion"),
                "filename", Data.str(d.data(), "filename"), "contentType", Data.str(d.data(), "contentType"), "size", Data.lng(d.data(), "size"), "sha256", Data.str(d.data(), "sha256"),
                "checkedOutBy", Data.str(d.data(), "checkedOutBy"), "ref", Data.str(d.data(), "ref"), "updatedBy", d.updatedBy(), "updatedAt", d.updatedAt().toString());
        return m;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> documents(String folder, String q, Principal by) {
        requireOn();
        if (folder != null && !folder.isBlank() && !mayUse(folder, by)) throw new PlatformException.Forbidden("This folder needs another permission.");
        RecordStore.Query query = RecordStore.Query.of(DOC).status("ACTIVE").limit(1000);
        if (folder != null && !folder.isBlank()) query = query.data("folder", folder);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(query)) {
            String f = Data.str(d.data(), "folder");
            if (f == null || f.isEmpty()) continue;    // attachments are listed through their object, never here
            if (!mayUse(f, by)) continue;
            if (q != null && !q.isBlank() && !(Data.str(d.data(), "name") + " " + Data.str(d.data(), "filename")).toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) continue;
            out.add(view(d));
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    @Transactional
    public Map<String, Object> upload(String folder, String name, String filename, String contentType, byte[] data, String note, Principal by) {
        requireOn();
        if (folder == null || folder.isBlank()) throw new PlatformException.Invalid("Choose a folder.");
        folder(folder);
        if (!mayUse(folder, by)) throw new PlatformException.Forbidden("This folder needs another permission.");
        String fn = cleanName(filename);
        checkContent(fn, contentType, data);
        String number = "D-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        Map<String, Object> header = Data.mapOf("name", name == null || name.isBlank() ? fn : name.trim(), "folder", folder, "ref", "", "currentVersion", 0L, "checkedOutBy", "");
        Doc d = store().insert(new Doc(0, DOC, number, null, "ACTIVE", null, null, null, 0, header, by.username(), now(), by.username(), now(), 0));
        return addVersion(d, fn, contentType, data, note, by, true);
    }

    @Transactional
    public Map<String, Object> newVersion(String number, String filename, String contentType, byte[] data, String note, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        if (!"ACTIVE".equals(d.status())) throw new PlatformException.Conflict("The document has been removed.");
        String f = Data.str(d.data(), "folder");
        if (f != null && !f.isEmpty() && !mayUse(f, by)) throw new PlatformException.Forbidden("This folder needs another permission.");
        String out = Data.str(d.data(), "checkedOutBy");
        if (out != null && !out.isEmpty() && !out.equals(by.username())) throw new PlatformException.Conflict("The document is checked out by " + out + ".");
        String fn = cleanName(filename);
        checkContent(fn, contentType, data);
        return addVersion(d, fn, contentType, data, note, by, false);
    }

    private Map<String, Object> addVersion(Doc d, String fn, String contentType, byte[] data, String note, Principal by, boolean first) {
        long next = Data.lng(d.data(), "currentVersion") + 1;
        long limit = config.number(DocumentsConfigKeys.MAX_VERSIONS, "*");
        if (limit > 0 && next > limit) throw new PlatformException.Conflict("The document already has the most versions allowed (" + limit + ").");
        String sha;
        try { sha = blobs.put(data, contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType); }
        catch (IOException e) { throw new PlatformException.Conflict("The file could not be stored: " + e.getMessage()); }
        Instant at = now();
        String ct = contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType;
        store().insert(new Doc(0, VERSION, d.number() + "#" + next, null, "ACTIVE", null, null, null, 0,
                Data.mapOf("doc", d.number(), "version", next, "sha256", sha, "size", (long) data.length, "contentType", ct, "filename", fn, "note", note == null ? "" : note), by.username(), at, by.username(), at, 0));
        Map<String, Object> h = new java.util.LinkedHashMap<>(d.data());
        h.put("currentVersion", next); h.put("sha256", sha); h.put("size", (long) data.length); h.put("contentType", ct); h.put("filename", fn);
        Doc cur = store().findForUpdate(DOC, d.number()).orElseThrow();
        if (!store().update(new Doc(cur.id(), DOC, cur.number(), null, cur.status(), null, null, null, 0, h, cur.createdBy(), cur.createdAt(), by.username(), at, cur.version()))) throw new PlatformException.Conflict("Changed by someone else; reload.");
        audit.record(AuditEvent.of(by.username(), MODULE, first ? "DMS_DOCUMENT_ADDED" : "DMS_VERSION_ADDED", "dms_document", d.number()).withDetail("version " + next + ", " + data.length + " bytes, " + sha.substring(0, 12)));
        return Data.mapOf("number", d.number(), "version", next, "sha256", sha, "size", (long) data.length, "filename", fn);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(String number, Principal by) {
        requireOn();
        Doc d = doc(number);
        guardRead(d, by);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc v : store().list(RecordStore.Query.of(VERSION).data("doc", number).limit(1000))) {
            out.add(Data.mapOf("version", Data.lng(v.data(), "version"), "filename", Data.str(v.data(), "filename"), "contentType", Data.str(v.data(), "contentType"), "size", Data.lng(v.data(), "size"),
                    "sha256", Data.str(v.data(), "sha256"), "note", Data.str(v.data(), "note"), "createdBy", v.createdBy(), "createdAt", v.createdAt().toString()));
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> (Long) m.get("version")).reversed());
        return out;
    }

    private void guardRead(Doc d, Principal by) {
        String f = Data.str(d.data(), "folder");
        String ref = Data.str(d.data(), "ref");
        if (f != null && !f.isEmpty()) { if (!mayUse(f, by)) throw new PlatformException.Forbidden("This folder needs another permission."); return; }
        if (ref != null && !ref.isEmpty()) { String[] r = ref.split("\\|", 2); if (!guardFor(r[0]).canRead(r[1], by)) throw new PlatformException.Forbidden("You may not see the files of this record."); return; }
        throw new PlatformException.Forbidden("No access.");
    }

    @Transactional(readOnly = true)
    public Map<String, Object> download(String number, Integer version, Principal by) {
        requireOn();
        Doc d = doc(number);
        guardRead(d, by);
        return content(d, version, by);
    }

    private Map<String, Object> content(Doc d, Integer version, Principal by) {
        if (!"ACTIVE".equals(d.status())) throw new PlatformException.NotFound("The document has been removed.");
        long v = version == null ? Data.lng(d.data(), "currentVersion") : version;
        Doc ver = store().find(VERSION, d.number() + "#" + v).orElseThrow(() -> new PlatformException.NotFound("No version " + v + "."));
        try {
            byte[] b = blobs.get(Data.str(ver.data(), "sha256")).orElseThrow(() -> new PlatformException.NotFound("The stored file is missing."));
            audit.record(AuditEvent.of(by.username(), MODULE, "DMS_DOWNLOADED", "dms_document", d.number()).withDetail("version " + v));
            return Data.mapOf("filename", Data.str(ver.data(), "filename"), "contentType", Data.str(ver.data(), "contentType"), "base64", Base64.getEncoder().encodeToString(b), "version", v, "sha256", Data.str(ver.data(), "sha256"));
        } catch (IOException e) { throw new PlatformException.Conflict("The stored file failed its integrity check: " + e.getMessage()); }
    }

    @Transactional
    public Map<String, Object> checkOut(String number, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        guardRead(d, by);
        String f = Data.str(d.data(), "folder");
        if (f == null || f.isEmpty()) throw new PlatformException.Conflict("Check-out applies to documents in folders.");
        String out = Data.str(d.data(), "checkedOutBy");
        if (out != null && !out.isEmpty()) throw new PlatformException.Conflict("Already checked out by " + out + ".");
        store().update(d.put("checkedOutBy", by.username()));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_CHECKED_OUT", "dms_document", number));
        return Data.mapOf("number", number, "checkedOutBy", by.username());
    }

    /** Check in: the holder cancels the check-out; adding a version through {@link #checkInWithVersion} does it in one step. A manager may force it. */
    @Transactional
    public Map<String, Object> cancelCheckOut(String number, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        String out = Data.str(d.data(), "checkedOutBy");
        if (out == null || out.isEmpty()) throw new PlatformException.Conflict("The document is not checked out.");
        if (!out.equals(by.username()) && !by.has(DocumentPermissions.DMS_MANAGE)) throw new PlatformException.Forbidden("Only " + out + " or a document manager can end the check-out.");
        store().update(d.put("checkedOutBy", ""));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_CHECK_OUT_ENDED", "dms_document", number).withDetail(out.equals(by.username()) ? "by holder" : "forced, held by " + out));
        return Data.mapOf("number", number, "checkedOutBy", "");
    }

    @Transactional
    public Map<String, Object> checkInWithVersion(String number, String filename, String contentType, byte[] data, String note, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        String out = Data.str(d.data(), "checkedOutBy");
        if (out == null || !out.equals(by.username())) throw new PlatformException.Conflict("The document is not checked out by you.");
        String fn = cleanName(filename);
        checkContent(fn, contentType, data);
        Map<String, Object> r = addVersion(d, fn, contentType, data, note, by, false);
        Doc cur = store().findForUpdate(DOC, number).orElseThrow();
        store().update(cur.put("checkedOutBy", ""));
        return r;
    }

    @Transactional
    public void removeDocument(String number, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        if (!"ACTIVE".equals(d.status())) return;
        if (!d.createdBy().equals(by.username()) && !by.has(DocumentPermissions.DMS_MANAGE)) throw new PlatformException.Forbidden("Only the person who added the document or a document manager can remove it.");
        store().update(d.withStatus("REMOVED"));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_DOCUMENT_REMOVED", "dms_document", number).withDetail("versions are kept"));
    }

    @Transactional
    public void restoreDocument(String number, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No document " + number + "."));
        if ("ACTIVE".equals(d.status())) return;
        store().update(d.withStatus("ACTIVE"));
        audit.record(AuditEvent.of(by.username(), MODULE, "DMS_DOCUMENT_RESTORED", "dms_document", number));
    }

    // ---- attachments (AttachmentApi) ---------------------------------------------------------------------------------------------

    private AttachmentGuard guardFor(String refType) {
        for (AttachmentGuard g : guards) if (g.refType().equals(refType)) return g;
        throw new PlatformException.Conflict("Files cannot be attached to " + refType + ": its owner module has not registered an access rule.");
    }

    private static String ref(String refType, String refId) {
        if (refType == null || !refType.matches("[a-z][a-z0-9_.]{1,40}") || refId == null || refId.isBlank() || refId.length() > 80 || refId.contains("|")) throw new PlatformException.Invalid("Bad object reference.");
        return refType + "|" + refId;
    }

    @Override @Transactional
    public Map<String, Object> attach(String refType, String refId, String filename, String contentType, byte[] data, String note, Principal by) {
        requireOn();
        String ref = ref(refType, refId);
        if (!guardFor(refType).canWrite(refId, by)) throw new PlatformException.Forbidden("You may not add files to this record.");
        String fn = cleanName(filename);
        checkContent(fn, contentType, data);
        for (Doc d : store().list(RecordStore.Query.of(DOC).status("ACTIVE").data("ref", ref).limit(500))) {
            if (fn.equals(Data.str(d.data(), "name"))) {
                Doc locked = store().findForUpdate(DOC, d.number()).orElseThrow();
                return addVersion(locked, fn, contentType, data, note, by, false);
            }
        }
        String number = "A-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        Doc d = store().insert(new Doc(0, DOC, number, null, "ACTIVE", null, null, null, 0, Data.mapOf("name", fn, "folder", "", "ref", ref, "currentVersion", 0L, "checkedOutBy", ""), by.username(), now(), by.username(), now(), 0));
        return addVersion(d, fn, contentType, data, note, by, true);
    }

    @Override @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String refType, String refId, Principal by) {
        requireOn();
        String ref = ref(refType, refId);
        if (!guardFor(refType).canRead(refId, by)) throw new PlatformException.Forbidden("You may not see the files of this record.");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(DOC).status("ACTIVE").data("ref", ref).limit(500))) out.add(view(d));
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    @Override @Transactional(readOnly = true)
    public Map<String, Object> download(String refType, String refId, String number, Integer version, Principal by) {
        requireOn();
        String ref = ref(refType, refId);
        if (!guardFor(refType).canRead(refId, by)) throw new PlatformException.Forbidden("You may not see the files of this record.");
        Doc d = doc(number);
        if (!ref.equals(Data.str(d.data(), "ref"))) throw new PlatformException.NotFound("No such file on this record.");
        return content(d, version, by);
    }

    @Override @Transactional
    public void remove(String refType, String refId, String number, Principal by) {
        requireOn();
        String ref = ref(refType, refId);
        if (!guardFor(refType).canWrite(refId, by)) throw new PlatformException.Forbidden("You may not remove files of this record.");
        Doc d = store().findForUpdate(DOC, number).orElseThrow(() -> new PlatformException.NotFound("No such file on this record."));
        if (!ref.equals(Data.str(d.data(), "ref"))) throw new PlatformException.NotFound("No such file on this record.");
        store().update(d.withStatus("REMOVED"));
        audit.record(AuditEvent.of(by.username(), MODULE, "ATTACHMENT_REMOVED", "dms_document", number).withDetail(ref));
    }

    @Override @Transactional(readOnly = true)
    public long count(String refType, String refId) {
        if (!enabled()) return 0;
        return store().list(RecordStore.Query.of(DOC).status("ACTIVE").data("ref", ref(refType, refId)).limit(500)).size();
    }
}
