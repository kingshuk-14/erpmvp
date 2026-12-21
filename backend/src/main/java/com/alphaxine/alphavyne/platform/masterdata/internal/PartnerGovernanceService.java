package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Duplicate detection (PLATFORM-137) and four-eyes change approval (PLATFORM-138) for business partners. Both are off by default. */
@Service
public class PartnerGovernanceService {
    private final MasterDataService partners;
    private final PartnerChangeStore store;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public PartnerGovernanceService(MasterDataService partners, PartnerChangeStore store, ConfigApi config, AuditLog audit, Clock clock) {
        this.partners = partners; this.store = store; this.config = config; this.audit = audit; this.clock = clock;
        partners.setGovernance(this);
    }

    public boolean approvalRequired() { return config.bool(MasterDataConfigKeys.CHANGE_APPROVAL, "*"); }

    public String duplicateMode() { String m = config.string(MasterDataConfigKeys.DUPLICATE_MODE, "*").toLowerCase(Locale.ROOT); return m.equals("warn") || m.equals("block") ? m : "off"; }

    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    public record Candidate(String number, String name, String taxId, String country, String why) {}

    /** Active partners that look like the same party: same tax ID, or the same name (ignoring case and punctuation) in the same country. */
    @Transactional(readOnly = true)
    public List<Candidate> duplicates(String name, String taxId, String country, String exceptNumber) {
        List<Candidate> out = new ArrayList<>();
        String n = norm(name), t = norm(taxId), c = country == null ? "" : country.trim();
        if (n.isEmpty() && t.isEmpty()) return out;
        String probe = (name == null ? "" : name.trim());
        List<BusinessPartner> pool = new ArrayList<>(partners.partners(probe.isEmpty() ? null : probe.split("\\s+")[0], null, 200));
        if (!t.isEmpty()) pool.addAll(partners.partners(taxId.trim(), null, 50));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (BusinessPartner p : pool) {
            if (!p.active() || p.number().equals(exceptNumber) || !seen.add(p.number())) continue;
            if (!t.isEmpty() && t.equals(norm(p.taxId()))) out.add(new Candidate(p.number(), p.name(), p.taxId(), p.country(), "same tax ID"));
            else if (!n.isEmpty() && n.equals(norm(p.name())) && (c.isEmpty() || p.country() == null || c.equalsIgnoreCase(p.country()))) out.add(new Candidate(p.number(), p.name(), p.taxId(), p.country(), "same name"));
        }
        return out;
    }

    /** Called by createPartner: block mode refuses, warn mode records the finding in the audit trail. */
    void onCreate(MasterDataService.PartnerRequest q, String actor) {
        String mode = duplicateMode();
        if (mode.equals("off")) return;
        List<Candidate> c = duplicates(q.name(), q.taxId(), q.country(), null);
        if (c.isEmpty()) return;
        String msg = "Possible duplicate of " + c.get(0).number() + " (" + c.get(0).why() + ")" + (c.size() > 1 ? " and " + (c.size() - 1) + " more" : "") + ".";
        if (mode.equals("block")) throw new PlatformException.Invalid(msg);
        audit.record(AuditEvent.of(actor, "masterdata", "BP_DUPLICATE_WARNING", "business_partner", "(new)").withDetail(msg));
    }

    /** The direct PUT is refused while approval is required, so a change cannot bypass the second pair of eyes. */
    public void assertDirectChangeAllowed() {
        if (approvalRequired()) throw new PlatformException.Conflict("Business partner changes need approval: submit a change request instead (masterdata.change_approval.enabled is on).");
    }

    public record ChangeView(long id, String partner, String requestedBy, String requestedAt, Map<String, Object> proposed, String status, String decidedBy, String decidedAt, String comment) {}

    private static ChangeView view(PartnerChangeStore.Change c) {
        return new ChangeView(c.id(), c.partnerNumber(), c.requestedBy(), c.requestedAt().toString(), Json.parseObject(c.payload()), c.status(), c.decidedBy(), c.decidedAt() == null ? null : c.decidedAt().toString(), c.comment());
    }

    @Transactional
    public ChangeView request(String number, MasterDataService.PartnerRequest q, String actor) {
        if (!approvalRequired()) throw new PlatformException.Conflict("Change approval is switched off (masterdata.change_approval.enabled); change the partner directly.");
        partners.partner(number);
        partners.checkPartner(q, partners.partner(number));
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("kind", q.kind()); p.put("name", q.name()); p.put("taxId", q.taxId()); p.put("country", q.country()); p.put("email", q.email()); p.put("phone", q.phone());
        p.put("city", q.city()); p.put("address", q.address()); p.put("roles", q.roles()); p.put("active", q.active());
        PartnerChangeStore.Change c = store.insert(number, actor, clock.instant(), Json.write(p));
        audit.record(AuditEvent.of(actor, "masterdata", "BP_CHANGE_REQUESTED", "business_partner", number).withDetail("request " + c.id()));
        return view(c);
    }

    @Transactional(readOnly = true)
    public List<ChangeView> changes(String status) { return store.list(status == null || status.isBlank() ? null : status.toUpperCase(Locale.ROOT), 200).stream().map(PartnerGovernanceService::view).toList(); }

    @SuppressWarnings("unchecked")
    @Transactional
    public ChangeView decide(long id, boolean approve, String comment, String actor) {
        PartnerChangeStore.Change c = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Change request not found."));
        if (!"PENDING".equals(c.status())) throw new PlatformException.Conflict("The request is already " + c.status() + ".");
        if (c.requestedBy().equals(actor)) throw new PlatformException.Forbidden("Nobody approves their own change (four eyes).");
        if (!approve && (comment == null || comment.isBlank())) throw new PlatformException.Invalid("Say why the change is rejected.");
        if (approve) {
            Map<String, Object> p = Json.parseObject(c.payload());
            MasterDataService.PartnerRequest q = new MasterDataService.PartnerRequest((String) p.get("kind"), (String) p.get("name"), (String) p.get("taxId"), (String) p.get("country"), (String) p.get("email"),
                    (String) p.get("phone"), (String) p.get("city"), (String) p.get("address"), (List<String>) p.get("roles"), (Boolean) p.get("active"), null);
            partners.updatePartner(c.partnerNumber(), q, c.requestedBy());      // the change is booked to the person who asked; the approval is audited below
        }
        if (!store.decide(id, approve ? "APPROVED" : "REJECTED", actor, clock.instant(), comment == null ? null : comment.trim())) throw new PlatformException.Conflict("The request was decided by someone else.");
        audit.record(AuditEvent.of(actor, "masterdata", approve ? "BP_CHANGE_APPROVED" : "BP_CHANGE_REJECTED", "business_partner", c.partnerNumber()).withDetail("request " + id + " by " + c.requestedBy()));
        return view(store.find(id).orElseThrow());
    }
}
