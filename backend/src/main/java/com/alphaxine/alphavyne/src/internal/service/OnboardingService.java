package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Supplier onboarding and qualification (SRC-003, SRC-012): documents collected per registration or vendor with verification (never by the person who entered them) and
 * expiry, the guided checklist that decides whether a registration can be approved, the supplier profile (qualification status, ESG and diversity data) and the
 * requalification sweep. Tax-ID validation is not done (approvals A-15).
 */
@Service("srcOnboardingService")   // explicit: hcm.internal.service.OnboardingService has the same simple name
public class OnboardingService {
    private final SrcCore core;

    public OnboardingService(SrcCore core) { this.core = core; }

    // ---- supplier documents -----------------------------------------------------------------------------------------------------------

    public Doc saveDocument(Doc d) {
        List<String> errors = new ArrayList<>();
        if (Data.str(d.data(), "registration") == null && Data.str(d.data(), "vendor") == null) errors.add("Name the registration or the vendor the document belongs to.");
        Doc type = core.ref(SrcDocTypes.R_SUP_DOCTYPE, Data.str(d.data(), "docType")).orElse(null);
        if (type != null && Data.bool(type.data(), "validityRequired") && Data.str(d.data(), "validTo") == null) errors.add("A " + Data.str(type.data(), "name") + " needs a 'valid until' date.");
        String from = Data.str(d.data(), "issuedOn"), to = Data.str(d.data(), "validTo");
        if (from != null && to != null && SrcCore.date(to).isBefore(SrcCore.date(from))) errors.add("'Valid until' cannot be before 'issued on'.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc actDocument(Doc d, String action, Principal by) {
        if ("verify".equals(action)) {
            if (by.username().equals(d.createdBy())) throw new PlatformException.Invalid("A document cannot be verified by the person who entered it.");
            String to = Data.str(d.data(), "validTo");
            if (to != null && SrcCore.date(to).isBefore(core.today())) throw new PlatformException.Invalid("The document ran out on " + to + "; ask the supplier for a new one.");
        }
        return d;
    }

    /** Whether a document counts today: verified and not past its validity. */
    private boolean valid(Doc doc) {
        if (!"VERIFIED".equals(doc.status())) return false;
        String to = Data.str(doc.data(), "validTo");
        return to == null || !SrcCore.date(to).isBefore(core.today());
    }

    // ---- guided checklist ------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> checklist(String registration) {
        Doc reg = core.store().find(SrcDocTypes.SUPPLIER_REG, registration).orElseThrow(() -> new PlatformException.NotFound("Registration " + registration + " not found."));
        List<Doc> docs = core.byField(SrcDocTypes.SUPDOC, "registration", registration);
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> blockers = new ArrayList<>();
        boolean requireDocs = core.config().bool(SrcConfigKeys.REQUIRE_DOCS, "*");
        for (Doc t : core.refs(SrcDocTypes.R_SUP_DOCTYPE).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList()) {
            boolean required = Data.bool(t.data(), "required");
            Doc best = null;
            for (Doc d : docs) {
                if (!t.number().equals(Data.str(d.data(), "docType"))) continue;
                if (best == null || valid(d) || (!valid(best) && "RECEIVED".equals(d.status()))) best = d;
            }
            String st = best == null ? "MISSING" : valid(best) ? "VERIFIED" : "VERIFIED".equals(best.status()) ? "EXPIRED" : best.status();
            rows.add(Data.mapOf("docType", t.number(), "name", Data.str(t.data(), "name"), "required", required, "status", st, "document", best == null ? null : best.number()));
            if (required && requireDocs && !"VERIFIED".equals(st)) blockers.add(Data.str(t.data(), "name") + " is " + st.toLowerCase(java.util.Locale.ROOT) + ".");
        }
        boolean needCompliance = core.config().bool(SrcConfigKeys.REQUIRE_COMPLIANCE, "*");
        String check = Data.str(reg.data(), "complianceCheck");
        if (needCompliance && !"CLEAR".equals(check)) blockers.add("The compliance check is " + (check == null ? "not recorded" : check) + ".");
        if ("FLAGGED".equals(check)) blockers.add("The compliance check is FLAGGED.");
        Map<String, Object> out = Data.mapOf("registration", registration, "status", reg.status(), "documents", rows, "complianceCheck", check, "complianceRequired", needCompliance, "documentsRequired", requireDocs, "blockers", blockers,
                "canApprove", blockers.isEmpty());
        return out;
    }

    // ---- registration actions -------------------------------------------------------------------------------------------------------------

    /** Guards of the approval of a registration; called before the vendor is created. */
    public void beforeApprove(Doc reg) {
        Map<String, Object> c = checklist(reg.number());
        @SuppressWarnings("unchecked") List<String> blockers = (List<String>) c.get("blockers");
        if (!blockers.isEmpty()) throw new PlatformException.Invalid(blockers);
    }

    /** After the vendor exists: a profile (PENDING qualification) for it, and the registration documents are attached to the vendor. */
    public void afterApprove(Doc reg, String vendor, Principal by) {
        Map<String, Object> data = Data.mapOf("vendor", vendor, "country", Data.str(reg.data(), "country"));
        if (Data.str(reg.data(), "category") != null) data.put("category", Data.str(reg.data(), "category"));
        if (core.profile(vendor).isEmpty()) {
            Doc p = core.insert(SrcDocTypes.SUPPROFILE, "PENDING", null, vendor, null, 0, data, by.username());
            core.links().link(new DocumentRef("SRC_SUPPLIER_REG", reg.number()), new DocumentRef("SRC_SUPPROFILE", p.number()), DocumentLinks.Kind.FOLLOW_ON, null, by.username());
        }
        for (Doc d : core.byField(SrcDocTypes.SUPDOC, "registration", reg.number())) core.save(d.put("vendor", vendor), by.username());
    }

    public Doc actRegistration(Doc reg, String action, Map<String, Object> params) {
        switch (action) {
            case "request_info" -> {
                @SuppressWarnings("unchecked") List<Object> asked = new ArrayList<>(reg.data().get("infoRequests") instanceof List<?> l ? (List<Object>) l : List.of());
                asked.add(Data.mapOf("at", core.now().toString(), "question", Data.str(params, "question")));
                return reg.put("infoRequests", asked);
            }
            case "compliance" -> { return reg.put("complianceCheck", Data.str(params, "result")).put("complianceNote", Data.str(params, "note") == null ? "" : Data.str(params, "note")); }
            default -> { return reg; }
        }
    }

    // ---- supplier profile ------------------------------------------------------------------------------------------------------------------

    public Doc saveProfile(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        String vendor = Data.str(d.data(), "vendor");
        for (Doc o : core.byField(SrcDocTypes.SUPPROFILE, "vendor", vendor)) if (!o.number().equals(d.number())) errors.add("Vendor " + vendor + " already has the profile " + o.number() + ".");
        for (String k : new String[] {"localContentPct", "esgScore", "financialScore"}) {
            if (d.data().get(k) != null && (Data.lng(d.data(), k) < 0 || Data.lng(d.data(), k) > 100)) errors.add(k + " must be between 0 and 100.");
        }
        if (d.data().get("carbonIntensity") != null && Data.lng(d.data(), "carbonIntensity") < 0) errors.add("The carbon intensity cannot be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc actProfile(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "qualify" -> {
                if (Data.bool(d.data(), "complianceFlag")) throw new PlatformException.Invalid("The supplier has an open compliance concern; clear it on the profile before qualifying.");
                String until = Data.str(params, "qualifiedUntil");
                if (until != null && SrcCore.date(until).isBefore(core.today())) throw new PlatformException.Invalid("'Qualified until' is in the past.");
                Doc out = d.put("qualifiedBy", by.username()).put("qualifiedOn", core.today().toString());
                if (until != null) out = out.put("qualifiedUntil", until);
                return out;
            }
            case "suspend", "block" -> { return d.put("statusReason", Data.str(params, "reason")).put("statusBy", by.username()); }
            default -> { return d; }
        }
    }

    /** Null if the vendor may be invited to sourcing events and auctions, else the reason. */
    public String inviteBlocker(String vendor, boolean requireQualified) {
        Optional<Doc> p = core.profile(vendor);
        if (p.isPresent() && "BLOCKED".equals(p.get().status())) return "Vendor " + vendor + " is blocked.";
        if (requireQualified && (p.isEmpty() || !"QUALIFIED".equals(p.get().status()))) return "Vendor " + vendor + " is not a qualified supplier" + (p.isEmpty() ? " (no supplier profile)." : " (" + p.get().status() + ").");
        return null;
    }

    /** Expired documents and qualifications: marked, and the buyers are alerted (run by the daily sweep). Returns what changed. */
    @Transactional
    public Map<String, Object> sweep(LocalDate today, String actor) {
        int docs = 0, quals = 0;
        for (Doc d : core.all(SrcDocTypes.SUPDOC, "VERIFIED")) {
            String to = Data.str(d.data(), "validTo");
            if (to != null && SrcCore.date(to).isBefore(today)) {
                core.save(d.withStatus("EXPIRED"), actor); docs++;
                core.alert("DOCUMENT_EXPIRY", Data.str(d.data(), "vendor"), d.number(), "Supplier document " + d.number() + " (" + Data.str(d.data(), "docType") + ") expired on " + to + ".", actor);
            }
        }
        for (Doc p : core.all(SrcDocTypes.SUPPROFILE, "QUALIFIED")) {
            String until = Data.str(p.data(), "qualifiedUntil");
            if (until != null && SrcCore.date(until).isBefore(today)) {
                core.save(p.withStatus("SUSPENDED").put("statusReason", "Qualification ran out on " + until), actor); quals++;
                core.alert("QUALIFICATION_EXPIRY", Data.str(p.data(), "vendor"), p.number(), "The qualification of vendor " + Data.str(p.data(), "vendor") + " ran out on " + until + "; the supplier is suspended until it is requalified.", actor);
            }
        }
        return Data.mapOf("documentsExpired", docs, "qualificationsSuspended", quals);
    }
}
