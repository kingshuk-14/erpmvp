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
        private final CrmA1Service a1;
        private final CrmB1Service b1;
        private final CrmB2Service b2;
        private final CrmW1Service w1;
        private final CrmW2Service w2;
        public LeadHook(CrmRules r) { this(r, null, null, null, null); }
        public LeadHook(CrmRules r, CrmA1Service a1) { this(r, a1, null, null, null); }
        public LeadHook(CrmRules r, CrmA1Service a1, CrmB1Service b1) { this(r, a1, b1, null, null); }
        public LeadHook(CrmRules r, CrmA1Service a1, CrmB1Service b1, CrmB2Service b2) { this(r, a1, b1, b2, null); }
        public LeadHook(CrmRules r, CrmA1Service a1, CrmB1Service b1, CrmB2Service b2, CrmW1Service w1) { this(r, a1, b1, b2, w1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public LeadHook(CrmRules r, CrmA1Service a1, CrmB1Service b1, CrmB2Service b2, CrmW1Service w1, CrmW2Service w2) { this.r = r; this.a1 = a1; this.b1 = b1; this.b2 = b2; this.w1 = w1; this.w2 = w2; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.LEAD; }
        @Override public boolean visible(Doc d, Principal by) { return b2 == null || b2.visible(d, by); }   // B2 CRM-047: own / team / all, only while crm.access.record_level is on
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc x = r.leadBeforeSave(d); if (b1 != null) x = b1.assignLead(x, creating);
            if (w1 != null) x = w1.leadSave(x, creating);   // W1 CRM-024: territory and owner pool for a lead still without an owner
            if (w2 != null) x = w2.consentSave(x, creating);   // W2 CRM-008
            x = a1 == null ? x : a1.ownerOnSave(x, by, creating);
            if (w1 != null) x = w1.automationSave(x, by);   // W1 CRM-048
            return b2 == null ? x : b2.withHistoryOnEdit(x, creating, by);
        }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return w1 != null && w1.routesThroughApproval(d, action); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("convert".equals(a)) return d.put("opportunity", Data.str(p, "opportunity"));
            if ("disqualify".equals(a)) return d.put("disqualifiedReason", Data.str(p, "reason"));
            if ("reassign".equals(a) && this.a1 != null) return this.a1.reassign(d, p, by);
            return w1 == null ? d : w1.automationTransition(d, a, by);
        }
    }

    @Component
    public static class ContactHook implements DocHook {
        private final CrmW1Service w1;
        private final CrmW2Service w2;
        public ContactHook() { this(null, null); }
        public ContactHook(CrmW1Service w1) { this(w1, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ContactHook(CrmW1Service w1, CrmW2Service w2) { this.w1 = w1; this.w2 = w2; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.CONTACT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            String email = Data.str(d.data(), "email");
            if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new PlatformException.Invalid("The email address '" + email + "' is not valid.");
            Doc x = w1 == null ? d : w1.ownerOnSave(d, by, creating);
            return w2 == null ? x : w2.consentSave(x, creating);   // W2 CRM-008
        }
    }

    @Component
    public static class OpportunityHook implements DocHook {
        private final CrmRules r;
        private final CrmA1Service a1;
        private final CrmB1Service b1;
        private final CrmB2Service b2;
        private final CrmW1Service w1;
        public OpportunityHook(CrmRules r) { this(r, null, null, null, null); }
        public OpportunityHook(CrmRules r, CrmA1Service a1) { this(r, a1, null, null, null); }
        public OpportunityHook(CrmRules r, CrmA1Service a1, CrmB1Service b1) { this(r, a1, b1, null, null); }
        public OpportunityHook(CrmRules r, CrmA1Service a1, CrmB1Service b1, CrmB2Service b2) { this(r, a1, b1, b2, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public OpportunityHook(CrmRules r, CrmA1Service a1, CrmB1Service b1, CrmB2Service b2, CrmW1Service w1) { this.r = r; this.a1 = a1; this.b1 = b1; this.b2 = b2; this.w1 = w1; }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return w1 != null && w1.routesThroughApproval(d, action); }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.OPPORTUNITY; }
        @Override public boolean visible(Doc d, Principal by) { return b2 == null || b2.visible(d, by); }   // B2 CRM-047: own / team / all, only while crm.access.record_level is on
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc x = r.opportunityBeforeSave(d); if (b1 != null) x = b1.opportunity(x);
            x = a1 == null ? x : a1.ownerOnSave(x, by, creating);
            if (w1 != null) x = w1.automationSave(x, by);   // W1 CRM-048
            if (b2 == null) return x;
            return b2.withHistoryOnEdit(b2.opportunityBeforeSave(x), creating, by);
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("reassign".equals(a) && a1 != null) return b2 == null ? a1.reassign(d, p, by) : b2.withTransitionHistory(a1.reassign(d, p, by), d, a, by);
            Doc x = r.opportunityTransition(d, a, p);
            x = b1 != null && "set_stage".equals(a) ? b1.opportunity(x) : x;   // the stage's required fields and process apply when an opportunity is moved
            if (w1 != null) x = w1.automationTransition(x, a, by);
            if (b2 == null) return x;
            if ("lose".equals(a)) x = b2.lose(x, p);
            return b2.withTransitionHistory(x, d, a, by);
        }
    }

    @Component
    public static class ActivityHook implements DocHook {
        private final Clock clock;
        private final CrmW1Service w1;
        public ActivityHook(Clock clock) { this(clock, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public ActivityHook(Clock clock, CrmW1Service w1) { this.clock = clock; this.w1 = w1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.ACTIVITY; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w1 == null ? d : w1.activitySave(d, by, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("complete".equals(a)) return d.put("completedAt", Instant.now(clock).toString()).put("completedBy", by.username()).put("outcome", Data.str(p, "outcome"));
            return d;
        }
    }

    @Component
    public static class TicketHook implements DocHook {
        private final CrmRules r;
        private final CrmA1Service a1;
        private final CrmB2Service b2;
        private final CrmW1Service w1;
        public TicketHook(CrmRules r) { this(r, null, null, null); }
        public TicketHook(CrmRules r, CrmA1Service a1) { this(r, a1, null, null); }
        public TicketHook(CrmRules r, CrmA1Service a1, CrmB2Service b2) { this(r, a1, b2, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public TicketHook(CrmRules r, CrmA1Service a1, CrmB2Service b2, CrmW1Service w1) { this.r = r; this.a1 = a1; this.b2 = b2; this.w1 = w1; }
        @Override public boolean routeThroughApproval(Doc d, String action, Principal by) { return w1 != null && w1.routesThroughApproval(d, action); }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.TICKET; }
        @Override public boolean visible(Doc d, Principal by) { return b2 == null || b2.visible(d, by); }   // B2 CRM-047: own / team / all, only while crm.access.record_level is on
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc x = a1 == null ? r.ticketBeforeSave(d, creating) : a1.ticketPost(r.ticketBeforeSave(a1.ticketPre(d, by, creating), creating), creating);
            if (w1 != null) x = w1.automationSave(w1.ticketSave(creating ? x : w1.ownerOnSave(x, by, false)), by);   // W1 CRM-035 asset, CRM-002 owner on edit, CRM-048
            return b2 == null ? x : b2.withHistoryOnEdit(b2.ticketBeforeSave(x), creating, by);
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            Doc x = r.ticketTransition(d, a, p); x = a1 == null ? x : a1.ticketTransition(x, a, p, by);
            if (w1 != null) x = w1.automationTransition(x, a, by);
            if (b2 == null) return x;
            b2.ticketTransition(d, a, p);   // classification is checked on the document as it stands
            return b2.withTransitionHistory(x, d, a, by);
        }
    }

    @Component
    public static class CampaignHook implements DocHook {
        private final CrmRules r;
        public CampaignHook(CrmRules r) { this.r = r; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.CAMPAIGN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return r.campaignBeforeSave(d); }
    }

    /** Opportunity team members and satisfaction results (wave B2). */
    @Component
    public static class B2DocHook implements DocHook {
        private final CrmB2Service b2;
        private final CrmW1Service w1;
        public B2DocHook(CrmB2Service b2) { this(b2, null); }
        @org.springframework.beans.factory.annotation.Autowired
        public B2DocHook(CrmB2Service b2, CrmW1Service w1) { this.b2 = b2; this.w1 = w1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.crm.api.CrmB2.OPP_TEAM; }
        @Override public boolean handles(String k) { return kind().equals(k) || com.alphaxine.alphavyne.crm.api.CrmB2.CSAT.equals(k); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return com.alphaxine.alphavyne.crm.api.CrmB2.CSAT.equals(d.kind()) ? (w1 == null ? b2.csatBeforeSave(d) : w1.csatSave(b2.csatBeforeSave(d))) : b2.teamBeforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return d.put("endedAt", java.time.Instant.now().toString()); }
    }

    /** Contact links, knowledge articles and installed assets (wave W1). */
    @Component
    public static class W1DocHook implements DocHook {
        private final CrmW1Service w1;
        public W1DocHook(CrmW1Service w1) { this.w1 = w1; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.crm.api.CrmW1.CONTACT_LINK; }
        @Override public boolean handles(String k) { return kind().equals(k) || com.alphaxine.alphavyne.crm.api.CrmW1.KB_ARTICLE.equals(k); }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return kind().equals(d.kind()) ? w1.contactLinkSave(d, creating) : d; }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (kind().equals(d.kind())) return d;
            return "use".equals(a) ? w1.kbUse(d, p, by) : d;
        }
    }
}
