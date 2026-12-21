package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.ps.api.PsW1;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * PS-061 the customer contract of a project and PS-049 the link of a resource to an employee. A contract names the customer, the validity, the value, the billing plan and the service level agreed; it is
 * checked against the project (same customer when the project has one, same currency) and cannot overlap another active contract of the project. With ps.contract.require_rate_card on it can be activated only
 * while a rate card row of the customer (or of the project) is valid at its start date, so the rates the contract bills with exist.
 */
public final class PsW1Contracts {
    private PsW1Contracts() {}

    @Component
    public static class ContractHook implements DocHook {
        private final RecordStores stores;
        private final ConfigApi config;

        public ContractHook(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW1.CONTRACT; }

        @Override
        public Doc beforeSave(Doc d, Principal by, boolean creating) {
            List<String> e = new ArrayList<>();
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElse(null);
            if (prj == null) throw new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " does not exist.");
            String pc = Data.str(prj.data(), "customer"), c = Data.str(d.data(), "customer");
            if (pc != null && c != null && !pc.equalsIgnoreCase(c)) e.add("The project belongs to customer " + pc + ", not " + c + ".");
            if (prj.currency() != null && !prj.currency().equals(d.currency())) e.add("The contract is in " + d.currency() + " but the project is in " + prj.currency() + ".");
            if (d.companyCode() != null && prj.companyCode() != null && !d.companyCode().equals(prj.companyCode())) e.add("The project belongs to company code " + prj.companyCode() + ".");
            if (Data.lng(d.data(), "contractValue") <= 0) e.add("The contract value must be greater than zero.");
            LocalDate from = date(d, "validFrom"), to = date(d, "validTo");
            if (from != null && to != null && to.isBefore(from)) e.add("The contract ends before it starts.");
            String plan = Data.str(d.data(), "billingPlan");
            if (plan != null) {
                Doc bp = stores.of("ps").find(PsDocTypes.BILLPLAN, plan).orElse(null);
                if (bp == null) e.add("Billing plan " + plan + " does not exist."); else if (!Data.str(d.data(), "project").equals(Data.str(bp.data(), "project"))) e.add("Billing plan " + plan + " belongs to project " + Data.str(bp.data(), "project") + ".");
            }
            if (!e.isEmpty()) throw new PlatformException.Invalid(e);
            return d;
        }

        private static LocalDate date(Doc d, String f) { String s = Data.str(d.data(), f); return s == null ? null : LocalDate.parse(s); }

        @Override
        public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            if (!"activate".equals(action)) return d;
            LocalDate from = date(d, "validFrom"), to = date(d, "validTo");
            String project = Data.str(d.data(), "project");
            for (Doc o : stores.of("ps").list(RecordStore.Query.of(PsW1.CONTRACT).status("ACTIVE").limit(5000))) {
                if (o.number().equals(d.number()) || !project.equals(Data.str(o.data(), "project"))) continue;
                LocalDate of = date(o, "validFrom"), ot = date(o, "validTo");
                boolean overlap = (to == null || !of.isAfter(to)) && (ot == null || !from.isAfter(ot));
                if (overlap) throw new PlatformException.Conflict("Contract " + o.number() + " of project " + project + " is active over the same dates; close it first.");
            }
            String linked = Data.str(d.data(), "billingPlan");
            if (linked != null && config.bool(com.alphaxine.alphavyne.ps.api.PsW2.CFG_CONTRACT_MATCH_PLAN, d.companyCode())) {   // PS-061
                Doc bp = stores.of("ps").find(PsDocTypes.BILLPLAN, linked).orElse(null);
                if (bp == null || Data.lng(bp.data(), "contractValue") != Data.lng(d.data(), "contractValue"))
                    throw new PlatformException.Invalid("The contract value " + Data.lng(d.data(), "contractValue") + " differs from the contract value of billing plan " + linked + " (" + (bp == null ? "not found" : Data.lng(bp.data(), "contractValue")) + "); " + com.alphaxine.alphavyne.ps.api.PsW2.CFG_CONTRACT_MATCH_PLAN + " is on.");
            }
            if (config.bool(PsW1.CFG_CONTRACT_RATE_CARD, d.companyCode())) {
                String customer = Data.str(d.data(), "customer");
                boolean card = stores.of("ps").list(RecordStore.Query.of("ref." + PsRevenue.RATE_CARD).status("ACTIVE").limit(10000)).stream().anyMatch(r -> {
                    String rc = Data.str(r.data(), "customer"), rp = Data.str(r.data(), "project");
                    if (!(customer.equalsIgnoreCase(rc == null ? "" : rc) || project.equals(rp))) return false;
                    LocalDate vf = LocalDate.parse(Data.str(r.data(), "validFrom")), vt = Data.str(r.data(), "validTo") == null ? null : LocalDate.parse(Data.str(r.data(), "validTo"));
                    return !vf.isAfter(from) && (vt == null || !vt.isBefore(from));
                });
                if (!card) throw new PlatformException.Invalid("No billing rate card of customer " + customer + " or project " + project + " is valid on " + from + " (" + PsW1.CFG_CONTRACT_RATE_CARD + " is on).");
            }
            return d;
        }
    }

    /** PS-049: a resource may name the employee behind it; the employee must exist, be active and stand for one resource only. */
    @Component
    public static class ResourceValidator implements RefValidator {
        private final RecordStores stores;
        private final EmployeeDirectory employees;

        public ResourceValidator(RecordStores stores, EmployeeDirectory employees) { this.stores = stores; this.employees = employees; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsDocTypes.RESOURCE; }

        @Override
        public List<String> validate(Ctx cx) {
            String emp = Data.str(cx.data(), "employee");
            if (emp == null || emp.isBlank()) return List.of();
            List<String> e = new ArrayList<>();
            EmployeeDirectory.Employee x = employees.find(emp.trim()).orElse(null);
            if (x == null) e.add("Employee " + emp + " does not exist."); else if (!x.active()) e.add("Employee " + emp + " is not active.");
            if (cx.active()) for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsDocTypes.RESOURCE).status("ACTIVE").limit(10000)))
                if (!o.number().equals(cx.code()) && emp.trim().equalsIgnoreCase(Data.str(o.data(), "employee"))) e.add("Employee " + emp + " is already resource " + o.number() + ".");
            return e;
        }
    }
}
