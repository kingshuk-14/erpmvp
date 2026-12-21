package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Segregation of duties: rules say two permissions must not be held by one person. Evaluated centrally: a report of every violating user (also
 * roles, and ADMIN users separately), optional enforcement on role / user changes (config iam.sod.enforce), and starter rules (demo configuration).
 */
@Service
public class SodService implements SodGuard {
    public static final String KIND = "SOD_RULE";
    private final RecordStores stores;
    private final IamStore iam;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public SodService(RecordStores stores, IamStore iam, IamService service, ConfigApi config, AuditLog audit, Clock clock) {
        this.stores = stores;
        this.iam = iam;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
        service.setSodGuard(this);
    }

    private RecordStore store() { return stores.of("iam"); }

    public List<Doc> rules() { return store().list(RecordStore.Query.of(KIND).limit(1000)); }

    public record RuleIn(String code, String permissionA, String permissionB, String description, Boolean active) {}

    @Transactional
    public Doc create(RuleIn in, String actor) {
        List<String> errors = new ArrayList<>();
        String code = in.code() == null ? "" : in.code().trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-Z0-9_\\-]{2,30}")) errors.add("Rule code must be 2-30 characters: A-Z, 0-9, _ and -.");
        Set<String> known = new TreeSet<>();
        iam.permissions().forEach(p -> known.add(p.code()));
        if (in.permissionA() == null || !known.contains(in.permissionA())) errors.add("Permission A is not in the catalogue.");
        if (in.permissionB() == null || !known.contains(in.permissionB())) errors.add("Permission B is not in the catalogue.");
        if (in.permissionA() != null && in.permissionA().equals(in.permissionB())) errors.add("The two permissions must differ.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Doc d = store().insert(new Doc(0, KIND, code, null, in.active() == null || in.active() ? "ACTIVE" : "INACTIVE", null, null, null, 0,
                Data.mapOf("permissionA", in.permissionA(), "permissionB", in.permissionB(), "description", in.description() == null ? "" : in.description().trim()),
                actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "iam", "SOD_RULE_CREATED", "sod_rule", code).withAfter(d.data()));
        return d;
    }

    @Transactional
    public Doc setActive(String code, boolean active, String actor) {
        Doc cur = store().findForUpdate(KIND, code).orElseThrow(() -> new PlatformException.NotFound("Rule not found."));
        Doc n = new Doc(cur.id(), KIND, code, null, active ? "ACTIVE" : "INACTIVE", null, null, null, 0, cur.data(), cur.createdBy(), cur.createdAt(), actor,
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), cur.version());
        if (!store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload.");
        audit.record(AuditEvent.of(actor, "iam", active ? "SOD_RULE_ENABLED" : "SOD_RULE_DISABLED", "sod_rule", code));
        return store().find(KIND, code).orElseThrow();
    }

    /** Active rules both of whose permissions are in {@code perms}. */
    List<Doc> conflicts(Set<String> perms) {
        List<Doc> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(KIND).status("ACTIVE").limit(1000))) {
            if (perms.contains(Data.str(r.data(), "permissionA")) && perms.contains(Data.str(r.data(), "permissionB"))) out.add(r);
        }
        return out;
    }

    public record Violation(String subjectType, String subject, String rule, String permissionA, String permissionB, String note) {}

    /** Every user (by their roles' union) and every non-ADMIN role that violates an active rule; ADMIN holders are listed with a note. */
    @Transactional(readOnly = true)
    public List<Violation> violations() {
        List<Violation> out = new ArrayList<>();
        Map<String, Set<String>> rolePerms = iam.effectiveRolePermissions();   // composite roles: a role holds what the roles it includes hold
        Map<String, Set<String>> userRoles = iam.allUserRoles();
        for (IamStore.User u : iam.users()) {
            if (!u.active()) continue;
            Set<String> roles = userRoles.getOrDefault(u.id(), Set.of());
            boolean admin = roles.contains(IamService.ADMIN_ROLE);
            Set<String> perms = new TreeSet<>(iam.permissionsOfUser(u.id()));
            for (Doc r : conflicts(perms)) {
                out.add(new Violation("USER", u.username(), r.number(), Data.str(r.data(), "permissionA"), Data.str(r.data(), "permissionB"),
                        admin ? "ADMIN holds every permission by design; compensating control: audit review" : "via roles " + roles));
            }
        }
        for (Map.Entry<String, Set<String>> e : rolePerms.entrySet()) {
            if (e.getKey().equals(IamService.ADMIN_ROLE)) continue;
            for (Doc r : conflicts(e.getValue())) {
                out.add(new Violation("ROLE", e.getKey(), r.number(), Data.str(r.data(), "permissionA"), Data.str(r.data(), "permissionB"), "role holds both sides"));
            }
        }
        return out;
    }

    private boolean enforce() { return config.bool(IamConfigKeys.SOD_ENFORCE, "*"); }

    @Override
    public void afterUserChange(String userId, String username) {
        if (!enforce()) return;
        Set<String> roles = iam.userRoles(userId);
        if (roles.contains(IamService.ADMIN_ROLE)) return;
        List<Doc> c = conflicts(new TreeSet<>(iam.permissionsOfUser(userId)));
        if (!c.isEmpty()) throw new PlatformException.Invalid("Segregation of duties: " + username + " would hold both sides of rule " + c.get(0).number() + " ("
                + Data.str(c.get(0).data(), "permissionA") + " and " + Data.str(c.get(0).data(), "permissionB") + ").");
    }

    @Override
    public void afterRoleChange(String roleCode) {
        if (!enforce()) return;
        Set<String> perms = iam.effectiveRolePermissions().getOrDefault(roleCode, Set.of());
        List<Doc> c = conflicts(perms);
        if (!c.isEmpty()) throw new PlatformException.Invalid("Segregation of duties: role " + roleCode + " would hold both sides of rule " + c.get(0).number() + ".");
        Map<String, Set<String>> userRoles = iam.allUserRoles();
        boolean composites = !iam.roleIncludes().isEmpty();   // a role that includes this one changes too: re-check every user
        for (IamStore.User u : iam.users()) {
            if (composites || userRoles.getOrDefault(u.id(), Set.of()).contains(roleCode)) afterUserChange(u.id(), u.username());
        }
    }

    /** Starter rules (generic good practice, demo configuration). Only when no rule exists. */
    @Transactional
    public int seedDefaultsIfEmpty() {
        if (!store().list(RecordStore.Query.of(KIND).limit(1)).isEmpty()) return 0;
        Set<String> known = new TreeSet<>();
        iam.permissions().forEach(p -> known.add(p.code()));
        String[][] s = {
            {"SOD-PR-APPROVE", "mm.pr.create", "mm.pr.approve", "Who raises a requisition should not approve it"},
            {"SOD-PO-APPROVE", "mm.po.create", "workflow.approval.level1", "Who raises purchase orders should not approve them"},
            {"SOD-GR-IV", "mm.gr.post", "mm.iv.post", "Who receives goods should not post the vendor invoice"},
            {"SOD-IV-APPROVE", "mm.iv.post", "workflow.approval.level1", "Who posts vendor invoices should not approve blocked ones or payment runs"},
            {"SOD-IV-PAY", "mm.iv.post", "fi.payrun.post", "Who posts vendor invoices should not release payments"},
            {"SOD-SUPPLIER", "src.supplier_reg.create", "src.supplier_reg.approve", "Who registers a supplier should not approve the registration"},
            {"SOD-VBANK-APPLY", "fi.vendor_bank_change.create", "fi.vendorbankchange.apply", "Who raises a vendor bank change should not apply it (A-1302)"},
            {"SOD-VBANK-PAY", "fi.vendorbankchange.apply", "fi.vendorpayment.post", "Who verifies vendor bank details should not post vendor payments (A-1302)"},
            {"SOD-NONPO-POST", "fi.nonpo_invoice.create", "fi.nonpoinvoice.post", "Who enters a vendor invoice without PO should not post it (A-1302)"},
            {"SOD-CLAIM-APPROVE", "fi.expense_claim.create", "fi.expenseclaim.approve", "Who types an expense claim should not approve it (A-1302)"},
            {"SOD-CLAIM-PAY", "fi.expenseclaim.approve", "fi.expenseclaim.pay", "Who approves an expense claim should not pay it (A-1302)"},
            {"SOD-ASSET-DEP", "fi.asset.create", "fi.asset.depreciate", "Who creates assets should not run depreciation"},
        };
        int n = 0;
        for (String[] r : s) {
            if (!known.contains(r[1]) || !known.contains(r[2])) continue;
            create(new RuleIn(r[0], r[1], r[2], "DEMO starter rule: " + r[3], true), "system");
            n++;
        }
        return n;
    }
}
