package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the wave W2 CRM documents: time entries, target groups and mailings. (Consent on leads and contacts runs from their own hooks.) */
public final class CrmW2Hooks {
    private CrmW2Hooks() {}

    @Component
    public static class TimeHook implements DocHook {
        private final CrmW2Service w2;
        public TimeHook(CrmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmW2.TICKET_TIME; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.timeSave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
            if ("approve".equals(action)) return w2.timeApprove(d);
            if ("write_off".equals(action)) return d.put("writeOffReason", com.alphaxine.alphavyne.platform.common.records.Data.str(p, "reason"));
            return d;
        }
    }

    @Component
    public static class GroupHook implements DocHook {
        private final CrmW2Service w2;
        public GroupHook(CrmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmW2.TARGET_GROUP; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "refresh".equals(action) || "activate".equals(action) ? w2.refreshGroup(d) : d; }
    }

    @Component
    public static class MailingHook implements DocHook {
        private final CrmW2Service w2;
        public MailingHook(CrmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmW2.MAILING; }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "send".equals(action) ? w2.sendMailing(d, by) : d; }
    }
}
