package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.crm.api.CrmFiles;
import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentApi;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcFiles;
import com.alphaxine.alphavyne.src.api.SrcW2;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * File storage for CRM and Sourcing documents (CRM-036, SRC files) on top of the platform attachment API (PLATFORM-096). It lives in the wiring package: CRM and Sourcing define the fail-closed interfaces
 * {@link CrmFiles} and {@link SrcFiles}, the documents module defines {@link AttachmentApi} and {@link AttachmentGuard}, and neither may import the other. Files are only reachable while the document store is switched on
 * ({@code documents.dms.enabled}) AND the module's own switch ({@code crm.files.enabled}, {@code src.files.enabled}) is on; the guard of the reference type checks the module's permission and that the document exists, so the attachment
 * endpoints of the documents module can never be used to reach these files without it. Malware scan, size, extension and content-type limits are those of the document store; the module's own limits apply first.
 */
public final class CommercialFileStores {
    private CommercialFileStores() {}

    static final String DMS_ENABLED = "documents.dms.enabled";
    public static final String CRM_REF = "crm.doc", SRC_REF = "src.doc";

    static String ref(String kind, String number) {
        if (kind == null || !kind.matches("[A-Za-z0-9_]{1,40}") || number == null || !number.matches("[A-Za-z0-9._/-]{1,36}")) throw new PlatformException.Invalid("Bad document reference.");
        return kind + ":" + number;
    }

    static Principal caller(String by) {
        Principal p = CurrentUser.require();
        if (by != null && !by.equals(p.username())) throw new PlatformException.Forbidden("Files are added in the name of the signed-in user only.");
        return p;
    }

    static Map<String, Object> pick(List<Map<String, Object>> files, String number) {
        return files.stream().filter(m -> number.equals(m.get("number"))).findFirst().orElse(Map.of());
    }

    static String name(Map<String, Object> m) { String f = Data.str(m, "filename"); return f.isEmpty() ? Data.str(m, "name") : f; }

    @Component
    public static class DmsCrmFiles implements CrmFiles {
        private final AttachmentApi attachments;
        private final ConfigApi config;

        public DmsCrmFiles(AttachmentApi attachments, ConfigApi config) { this.attachments = attachments; this.config = config; }

        @Override public boolean available() { return config.bool(DMS_ENABLED, "*"); }

        @Override public FileRef put(String kind, String number, String name, String contentType, byte[] content, String by) {
            if (!available()) throw new PlatformException.Conflict("File storage is not available (the document store is switched off).");
            Principal p = caller(by);
            Map<String, Object> r = attachments.attach(CRM_REF, ref(kind, number), name, contentType, content, null, p);
            return new FileRef(Data.str(r, "number"), Data.str(r, "filename"), contentType, Data.lng(r, "size"), p.username(), java.time.Instant.now().toString());
        }

        @Override public List<FileRef> list(String kind, String number) {
            if (!available()) return List.of();
            Principal p = CurrentUser.require();
            return attachments.list(CRM_REF, ref(kind, number), p).stream()
                    .map(m -> new FileRef(Data.str(m, "number"), name(m), Data.str(m, "contentType"), Data.lng(m, "size"), Data.str(m, "updatedBy"), Data.str(m, "updatedAt"))).toList();
        }
    }

    @Component
    public static class DmsSrcFiles implements SrcFiles {
        private final AttachmentApi attachments;
        private final ConfigApi config;

        public DmsSrcFiles(AttachmentApi attachments, ConfigApi config) { this.attachments = attachments; this.config = config; }

        @Override public boolean available() { return config.bool(DMS_ENABLED, "*"); }

        @Override public FileRef put(String kind, String number, String name, String contentType, byte[] content, String by) {
            if (!available()) throw new PlatformException.Conflict("File storage is not available (the document store is switched off).");
            Principal p = caller(by);
            Map<String, Object> r = attachments.attach(SRC_REF, ref(kind, number), name, contentType, content, null, p);
            return new FileRef(Data.str(r, "number"), Data.str(r, "filename"), contentType, Data.lng(r, "size"), p.username(), java.time.Instant.now().toString());
        }

        @Override public List<FileRef> list(String kind, String number) {
            if (!available()) return List.of();
            Principal p = CurrentUser.require();
            return attachments.list(SRC_REF, ref(kind, number), p).stream()
                    .map(m -> new FileRef(Data.str(m, "number"), name(m), Data.str(m, "contentType"), Data.lng(m, "size"), Data.str(m, "updatedBy"), Data.str(m, "updatedAt"))).toList();
        }
    }

    /** Who may see and add files on a CRM document: the module permission, the module switch and an existing document. */
    @Component
    public static class CrmFileGuard implements AttachmentGuard {
        private final RecordStores stores;
        private final ConfigApi config;

        public CrmFileGuard(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override public String refType() { return CRM_REF; }

        private boolean ok(String refId, Principal by, String permission) {
            if (!config.bool(CrmW2.CFG_FILES, null) || !by.has(permission) || refId == null || !refId.contains(":")) return false;
            String[] r = refId.split(":", 2);
            Optional<?> d = stores.of("crm").find(r[0], r[1]);
            return d.isPresent();
        }

        @Override public boolean canRead(String refId, Principal by) { return ok(refId, by, CrmW2.P_FILES_READ); }

        @Override public boolean canWrite(String refId, Principal by) { return ok(refId, by, CrmW2.P_FILES); }
    }

    /** Who may see and add files on a sourcing document: the module permission, the module switch and an existing document. */
    @Component
    public static class SrcFileGuard implements AttachmentGuard {
        private final RecordStores stores;
        private final ConfigApi config;

        public SrcFileGuard(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override public String refType() { return SRC_REF; }

        private boolean ok(String refId, Principal by, String permission) {
            if (!config.bool(SrcW2.CFG_FILES, null) || !by.has(permission) || refId == null || !refId.contains(":")) return false;
            String[] r = refId.split(":", 2);
            return stores.of("src").find(r[0], r[1]).isPresent();
        }

        @Override public boolean canRead(String refId, Principal by) { return ok(refId, by, SrcW2.P_FILES_READ); }

        @Override public boolean canWrite(String refId, Principal by) { return ok(refId, by, SrcW2.P_FILES); }
    }
}
