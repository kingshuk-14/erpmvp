package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.notify.api.NotifyTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** PLATFORM-075: CSV import of notification templates and rules (reference data; same checks and audit as the Admin Console). */
public final class NotifyImporters {
    private NotifyImporters() {}

    @Component
    public static class Templates extends RefKindImporter {
        public Templates(ReferenceApi refs) { super(refs, kindOf(new NotifyTypes(), NotifyTypes.TEMPLATE), "NOTIFY_TEMPLATE", "Notification templates", 910); }
    }

    @Component
    public static class Rules extends RefKindImporter {
        public Rules(ReferenceApi refs) { super(refs, kindOf(new NotifyTypes(), NotifyTypes.RULE), "NOTIFY_RULE", "Notification rules", 911); }
    }

    @Component
    public static class OutputRules extends RefKindImporter {
        public OutputRules(ReferenceApi refs) { super(refs, kindOf(new NotifyTypes(), NotifyTypes.OUTPUT_RULE), "NOTIFY_OUTPUT_RULE", "Output determination rules", 912); }
    }
}
