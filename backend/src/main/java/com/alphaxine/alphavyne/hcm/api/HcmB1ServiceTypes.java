package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/** Wave B1 employee lifecycle and service: exit interviews and reasons (HCM-069), assets (HCM-125), policies and acknowledgement (HCM-109), announcements (HCM-110), HR helpdesk cases (HCM-108), headcount budget (HCM-122). */
final class HcmB1ServiceTypes {
    private HcmB1ServiceTypes() {}

    static List<DocType> docTypes() {
        DocType xi = base(EXITINT, "Exit interview", "XI").statuses("SCHEDULED", "DONE", "WAIVED").initial("SCHEDULED").editable("SCHEDULED")
                .field(Field.doc("employee", "Leaving employee", true, EMPLOYEE)).field(Field.doc("resignation", "Resignation", false, RESIGNATION)).field(Field.doc("interviewer", "Interviewer (an HR employee)", false, EMPLOYEE)).field(date("interviewDate", "Interview date", false))
                .field(Field.ref("reasonCode", "Main reason for leaving", false, R_EXIT_REASON)).field(Field.enumOf("destination", "Going to", false, "COMPETITOR", "CLIENT", "OTHER_EMPLOYER", "STUDY", "SELF_EMPLOYED", "OTHER"))
                .field(bool("wouldRehire", "Would be rehired")).field(bool("wouldRecommend", "Would recommend the company")).field(area("feedback", "Feedback (confidential: HR only)", false))
                .transition(t("complete", "Record the interview as done", s("SCHEDULED"), "DONE", "hcm.exitint.manage"))
                .transition(t("waive", "Waive (person declined or left early)", s("SCHEDULED"), "WAIVED", "hcm.exitint.manage", text("reason", "Reason", true))).build();
        DocType asset = base(EMPASSET, "Issued asset", "EA").statuses("ISSUED", "RETURNED", "LOST").initial("ISSUED").editable("ISSUED")
                .field(Field.doc("employee", "Holder", true, EMPLOYEE)).field(Field.ref("assetType", "Asset type", true, R_ASSET_TYPE)).field(text("description", "Description", true)).field(text("serialNo", "Serial or tag number", false))
                .field(date("issuedOn", "Issued on", true)).field(date("returnedOn", "Returned on", false)).field(text("note", "Note", false))
                .transition(t("return", "Record the return", s("ISSUED"), "RETURNED", "hcm.empasset.manage", date("returnedOn", "Returned on", true)))
                .transition(t("lost", "Record as lost or written off", s("ISSUED"), "LOST", "hcm.empasset.manage", text("reason", "Reason", true))).build();
        DocType pol = base(POLICY, "Policy", "PL").statuses("DRAFT", "PUBLISHED", "RETIRED").initial("DRAFT").editable("DRAFT")
                .field(text("title", "Title", true)).field(text("version", "Version", true)).field(area("body", "Text or link to the document", true)).field(date("effectiveDate", "Effective from", true)).field(bool("requiresAck", "Everyone must acknowledge it"))
                .field(text("publishedOn", "Published on (set by the system)", false))
                .transition(t("publish", "Publish (creates an acknowledgement request for every active employee when acknowledgement is required)", s("DRAFT"), "PUBLISHED", "hcm.policy.publish"))
                .transition(t("retire", "Retire", s("PUBLISHED"), "RETIRED", "hcm.policy.publish")).build();
        DocType ack = base(POLICYACK, "Policy acknowledgement", "PA").statuses("PENDING", "ACKNOWLEDGED").initial("PENDING").editable()
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.doc("policy", "Policy", true, POLICY)).field(date("dueDate", "Acknowledge by", false)).field(text("acknowledgedOn", "Acknowledged on", false))
                .transition(t("acknowledge", "I have read and accept this policy", s("PENDING"), "ACKNOWLEDGED", "hcm.policyack.acknowledge")).build();
        DocType ann = base(ANNOUNCEMENT, "Announcement", "AN").statuses("DRAFT", "PUBLISHED", "ARCHIVED").initial("DRAFT").editable("DRAFT")
                .field(text("title", "Title", true)).field(area("body", "Message", true)).field(date("showFrom", "Show from", false)).field(date("showUntil", "Show until", false))
                .transition(t("publish", "Publish to all employees", s("DRAFT"), "PUBLISHED", "hcm.announcement.publish"))
                .transition(t("archive", "Archive", s("PUBLISHED"), "ARCHIVED", "hcm.announcement.publish")).build();
        DocType hc = base(HRCASE, "HR helpdesk case", "HC").statuses("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED").initial("OPEN").editable("OPEN")
                .field(Field.doc("employee", "Raised by", true, EMPLOYEE)).field(Field.ref("category", "Category", true, R_CASE_CATEGORY)).field(text("subject", "Subject", true)).field(area("description", "Describe the question or problem", true))
                .field(bool("confidential", "Confidential: only HR case handlers and the person see it")).field(Field.doc("handler", "Handled by", false, EMPLOYEE)).field(date("dueDate", "Answer by (from the category's service level)", false))
                .field(text("resolution", "Resolution", false)).field(text("resolvedOn", "Resolved on (set by the system)", false))
                .transition(t("assign", "Assign to a handler", s("OPEN", "IN_PROGRESS"), "IN_PROGRESS", "hcm.hrcase.handle", Field.doc("handler", "Handler", true, EMPLOYEE)))
                .transition(t("resolve", "Resolve", s("OPEN", "IN_PROGRESS"), "RESOLVED", "hcm.hrcase.handle", text("resolution", "Resolution", true)))
                .transition(t("reopen", "Reopen", s("RESOLVED"), "IN_PROGRESS", "hcm.hrcase.create"))
                .transition(t("close", "Close", s("RESOLVED"), "CLOSED", "hcm.hrcase.create")).build();
        return List.of(xi, asset, pol, ack, ann, hc);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_EXIT_REASON, "Exit reasons (HCM-069): why people leave, for attrition analysis. None shipped", List.of(text("name", "Name", true), Field.enumOf("kind", "Initiated by", true, "VOLUNTARY", "INVOLUNTARY", "OTHER"), bool("regretted", "Regretted loss"), bool("demo", "DEMO record")), "exitreason"),
                new RefKind(MODULE, R_ASSET_TYPE, "Asset types (HCM-125): laptop, access card and so on. None shipped", List.of(text("name", "Name", true), bool("demo", "DEMO record")), "assettype"),
                new RefKind(MODULE, R_CASE_CATEGORY, "HR helpdesk categories (HCM-108) with their answer time. None shipped", List.of(text("name", "Name", true), num("slaHours", "Answer within this many hours (blank = hcm.helpdesk.default_sla_hours)", false), text("handlerLogin", "Login of the default handler", false), bool("demo", "DEMO record")), "casecategory"),
                new RefKind(MODULE, R_HC_BUDGET, "Headcount budget (HCM-122): approved heads per organisation unit or cost centre and period. Enter your own plan", List.of(text("scope", "Cost centre (CC-…) or organisation unit (OU-…)", true), num("year", "Year", true), num("approvedHeads", "Approved heads at year end", true), text("note", "Note", false), bool("demo", "DEMO record")), "headcountbudget"),
                new RefKind(MODULE, R_PLAN_SCENARIO, "Workforce plan scenarios (HCM-096): hires and attrition per month for a projection. Your own assumptions; none shipped", List.of(text("name", "Name", true), num("months", "Months to project (1 to 36)", true), num("monthlyHires", "Hires per month", false), num("monthlyAttritionBp", "Leavers per month in basis points of the headcount (100 = 1 percent)", false), num("startHeads", "Starting headcount (blank = today's active headcount)", false), num("avgMonthlyCost", "Planning cost per head per month, your own assumption, in the company currency (blank = no cost projection)", false), num("costPerHire", "One-off cost per hire (recruiting, onboarding), your own assumption", false), bool("demo", "DEMO record")), "planscenario"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(R_EXIT_REASON, "DEMO-BETTER-OFFER", Map.of("name", "Better offer (demo)", "kind", "VOLUNTARY", "regretted", true, "demo", true)),
                new RefSeed(R_ASSET_TYPE, "DEMO-LAPTOP", Map.of("name", "Laptop (demo)", "demo", true)),
                new RefSeed(R_CASE_CATEGORY, "DEMO-GENERAL", Map.of("name", "General HR question (demo)", "slaHours", 48L, "demo", true)));
    }
}
