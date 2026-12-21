package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class DocumentsConfigKeys implements ConfigKeyProvider {
    public static final String DMS_ENABLED = "documents.dms.enabled", MAX_BYTES = "documents.dms.max_bytes", BLOCKED = "documents.dms.blocked_extensions", ALLOWED_TYPES = "documents.dms.allowed_content_types",
            SCAN_REQUIRED = "documents.upload.scan_required", MAX_VERSIONS = "documents.dms.max_versions", ARCHIVE_ENABLED = "documents.archive.enabled", ARCHIVE_MAX_BYTES = "documents.archive.max_bytes";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(DMS_ENABLED, ValueType.BOOLEAN, "Document store and file attachments (folders, documents, versions, check-out). Off: every document endpoint refuses and nothing is stored", false),
                new ConfigKeySpec(MAX_BYTES, ValueType.NUMBER, "Largest uploaded file in bytes (the object-store limit alphavyne.storage.max-bytes also applies)", 10485760L),
                new ConfigKeySpec(BLOCKED, ValueType.STRING_LIST, "File extensions that are refused on upload (no dot, lower case)", List.of("exe", "bat", "cmd", "com", "scr", "msi", "jar", "js", "vbs", "ps1", "sh", "dll")),
                new ConfigKeySpec(ALLOWED_TYPES, ValueType.STRING_LIST, "Content types accepted on upload; empty = any type that is not blocked by extension", List.of()),
                new ConfigKeySpec(SCAN_REQUIRED, ValueType.BOOLEAN, "Refuse every upload unless a malware scanner (UploadScanner) is installed and finds the file clean. No scanner ships (A-2000); on without one, uploads stop", false),
                new ConfigKeySpec(ARCHIVE_ENABLED, ValueType.BOOLEAN, "Archive of issued output (PLATFORM-057): modules that issue a PDF store the exact bytes, and later requests return those bytes. Off: nothing is archived and PDFs are produced as before (A-2290)", false),
                new ConfigKeySpec(ARCHIVE_MAX_BYTES, ValueType.NUMBER, "Largest file the archive accepts, in bytes (0 = only the object-store limit)", 5242880L),
                new ConfigKeySpec(MAX_VERSIONS, ValueType.NUMBER, "Most versions kept per document (0 = unlimited; older ones are never deleted, a new version is refused at the limit)", 0L));
    }
}
