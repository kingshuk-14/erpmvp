package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class CrmHooks {
    private CrmHooks() {}

    @Component
    public static class LeadHook implements DocHook {
        private final CrmRules r;
        public LeadHook(CrmRules r) { this.r = r; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.LEAD; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return r.leadBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("convert".equals(a)) return d.put("opportunity", Data.str(p, "opportunity"));
            if ("disqualify".equals(a)) return d.put("disqualifiedReason", Data.str(p, "reason"));
            return d;
        }
    }

    @Component
    public static class ContactHook implements DocHook {
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.CONTACT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            String email = Data.str(d.data(), "email");
            if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new PlatformException.Invalid("The email address '" + email + "' is not valid.");
            return d;
        }
    }

    @Component
    public static class OpportunityHook implements DocHook {
        private final CrmRules r;
        public OpportunityHook(CrmRules r) { this.r = r; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.OPPORTUNITY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return r.opportunityBeforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return r.opportunityTransition(d, a, p); }
    }

    @Component
    public static class ActivityHook implements DocHook {
        private final Clock clock;
        public ActivityHook(Clock clock) { this.clock = clock; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.ACTIVITY; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("complete".equals(a)) return d.put("completedAt", Instant.now(clock).toString()).put("completedBy", by.username()).put("outcome", Data.str(p, "outcome"));
            return d;
        }
    }

    @Component
    public static class TicketHook implements DocHook {
        private final CrmRules r;
        public TicketHook(CrmRules r) { this.r = r; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.TICKET; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return r.ticketBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return r.ticketTransition(d, a, p); }
    }

    @Component
    public static class CampaignHook implements DocHook {
        private final CrmRules r;
        public CampaignHook(CrmRules r) { this.r = r; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.CAMPAIGN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return r.campaignBeforeSave(d); }
    }
}
