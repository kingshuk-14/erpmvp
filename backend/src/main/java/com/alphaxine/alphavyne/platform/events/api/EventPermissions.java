package com.alphaxine.alphavyne.platform.events.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class EventPermissions implements PermissionProvider {
    public static final String OUTBOX_READ = "events.outbox.read";
    public static final String OUTBOX_DISPATCH = "events.outbox.dispatch";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(OUTBOX_READ, "View the event outbox"),
                new PermissionDef(OUTBOX_DISPATCH, "Run the outbox dispatcher and retry failed events"));
    }
}
