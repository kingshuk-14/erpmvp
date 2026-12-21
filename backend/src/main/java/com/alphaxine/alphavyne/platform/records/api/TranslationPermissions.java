package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;
import org.springframework.stereotype.Component;

/** Read and maintain the translation tables (PLATFORM-083/084). Reading the bundle itself needs only a sign-in. */
@Component
public class TranslationPermissions implements PermissionProvider {
    @Override public List<PermissionDef> permissions() { return RecordPermissions.forModule(new TranslationTypes()); }
}
