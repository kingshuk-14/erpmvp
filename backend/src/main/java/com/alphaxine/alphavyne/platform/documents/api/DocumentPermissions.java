package com.alphaxine.alphavyne.platform.documents.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class DocumentPermissions implements PermissionProvider {
    public static final String FLOW_READ = "documents.flow.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FLOW_READ, "View the document flow (which documents followed which)"));
    }
}
