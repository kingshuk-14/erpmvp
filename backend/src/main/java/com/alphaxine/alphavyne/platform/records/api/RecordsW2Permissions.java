package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class RecordsW2Permissions implements PermissionProvider {
    public static final String FEED_READ = "records.feed.read";

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FEED_READ, "Read the incremental data feed of document kinds (for BI tools); the kind's own read permission and scope still apply"));
    }
}
