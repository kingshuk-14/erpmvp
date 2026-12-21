package com.alphaxine.alphavyne.platform.documents.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class DocumentPermissions implements PermissionProvider {
    public static final String FLOW_READ = "documents.flow.read", DMS_READ = "documents.dms.read", DMS_WRITE = "documents.dms.write", DMS_MANAGE = "documents.dms.manage", ATTACH_USE = "documents.attachment.use", ARCHIVE_READ = "documents.archive.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(ARCHIVE_READ, "See the archive of issued output (who issued what, the hash) and download or verify an archived file"),
                new PermissionDef(FLOW_READ, "View the document flow (which documents followed which)"),
                new PermissionDef(DMS_READ, "Read folders, documents and versions in the document store (and download them), where the folder's own access permission allows"),
                new PermissionDef(DMS_WRITE, "Upload documents and new versions, check out and check in (not into a folder that needs another permission you lack)"),
                new PermissionDef(DMS_MANAGE, "Create and remove folders, set a folder's access permission, remove and restore documents of other people, force a check-in"),
                new PermissionDef(ATTACH_USE, "Use the generic file attachment endpoints; each object type's owner module still decides who sees and changes its files"));
    }
}
