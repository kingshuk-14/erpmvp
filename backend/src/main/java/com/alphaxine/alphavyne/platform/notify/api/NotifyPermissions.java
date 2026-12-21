package com.alphaxine.alphavyne.platform.notify.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NotifyPermissions implements PermissionProvider {
    public static final String INBOX_READ = "notify.inbox.read", TEMPLATE_PREVIEW = "notify.template.preview", LOG_READ = "notify.log.read", OUTPUT_RESOLVE = "notify.output.resolve";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new NotifyTypes(), new PermissionDef(INBOX_READ, "See and mark as read my own notifications"),
                new PermissionDef(OUTPUT_RESOLVE, "Ask which outputs (print, e-mail, portal) a document type gets for a company and country"), new PermissionDef(TEMPLATE_PREVIEW, "Preview a notification template with sample values"), new PermissionDef(LOG_READ, "View the notifications created for all users (content of messages: restricted)"));
    }
}
