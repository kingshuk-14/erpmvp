package com.alphaxine.alphavyne.platform.config.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ConfigPermissions implements PermissionProvider {
    public static final String ITEM_READ = "config.item.read";
    public static final String ITEM_DRAFT = "config.item.draft";
    public static final String ITEM_ACTIVATE = "config.item.activate";
    public static final String ITEM_EXPORT = "config.item.export";
    public static final String ITEM_IMPORT = "config.item.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(ITEM_READ, "View configuration items, drafts and history"),
                new PermissionDef(ITEM_DRAFT, "Create or discard configuration drafts"),
                new PermissionDef(ITEM_ACTIVATE, "Activate a configuration draft"),
                new PermissionDef(ITEM_EXPORT, "Export a signed configuration transport bundle"),
                new PermissionDef(ITEM_IMPORT, "Import a signed configuration transport bundle as drafts"));
    }
}
