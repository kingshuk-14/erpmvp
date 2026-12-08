package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes the permission catalogue declared by modules into iam.permission, keeps ADMIN holding all of it, and
 * creates the default roles the first time they are missing. Default roles are derived from the catalogue by pattern
 * so iam never imports another module. After creation their permissions belong to the administrator.
 */
@Service
public class PermissionSync {
    private static final java.util.Set<String> ESS = java.util.Set.of("hcm.module.access", "hcm.self.read", "hcm.inbox.read", "hcm.orgchart.read", "hcm.leavebalance.read", "hcm.employee.read", "hcm.position.read",
            "hcm.leaverequest.read", "hcm.leaverequest.create", "hcm.leaverequest.submit", "hcm.timesheet.read", "hcm.timesheet.create", "hcm.timesheet.submit", "hcm.task.read", "hcm.task.complete",
            "hcm.goal.read", "hcm.goal.create", "hcm.checkin.read", "hcm.checkin.create", "hcm.feedback.read", "hcm.feedback.create", "hcm.rcycle.read", "hcm.review.read", "hcm.review.create", "hcm.review.self",
            "hcm.cassess.read", "hcm.cassess.create", "hcm.idp.read", "hcm.idp.create", "hcm.enrolment.read", "hcm.enrolment.create", "hcm.session.read", "hcm.survey.read", "hcm.survey.respond",
            "hcm.empdoc.read", "hcm.jobhistory.read", "hcm.onboarding.read", "hcm.statement.read", "hcm.equity.read", "hcm.salary.read", "hcm.cplan.read", "hcm.succession.read");
    private static final java.util.Set<String> MANAGER_EXTRA = java.util.Set.of("hcm.leaverequest.decide", "hcm.timesheet.decide", "hcm.goal.activate", "hcm.review.manager", "hcm.idp.activate", "hcm.enrolment.update",
            "hcm.ccycle.read", "hcm.cplan.create", "hcm.cplan.submit", "hcm.compbudget.read", "hcm.requisition.read", "hcm.requisition.create", "hcm.requisition.submit", "hcm.candidate.read", "hcm.application.read",
            "hcm.interview.read", "hcm.interview.create", "hcm.scorecard.read", "hcm.scorecard.create", "hcm.scorecard.submit", "hcm.task.update");

    private final IamStore store;
    private final List<PermissionProvider> providers;

    public PermissionSync(IamStore store, List<PermissionProvider> providers) {
        this.store = store;
        this.providers = providers;
    }

    /** Default roles (demo/starter configuration): code, name, description, selector over the catalogue. */
    record Seed(String code, String name, String description, Predicate<PermissionDef> selector) {}

    static List<Seed> seeds() {
        Set<String> cfgModules = Set.of("org", "numbering", "config", "masterdata");
        // Finance configuration (switching a company on, account determination) is for configuration managers; closing a fiscal year
        // is irreversible and is held back from the starter finance role: an administrator grants fi.year_end.close deliberately.
        Set<String> fiConfig = Set.of("fi.determination.update", "fi.company.create", "fi.company.update", "fi.account.assign");
        Set<String> fiHeldBack = Set.of("fi.year_end.close");
        // Procure-to-pay starter roles. Buyers cannot approve what they create (maker-checker): approvals and releases belong to the approver role.
        // Direct approvals (no chain involved) belong to the approver role. Actions that go through an approval chain (release an order, award, activate a contract,
        // release a blocked invoice) are triggered by the buyer and decided by someone holding the chain's level permission (workflow.approval.level1).
        Set<String> approvals = Set.of("mm.pr.approve", "mm.iv.cancel", "mm.gr.reverse", "src.supplier_reg.approve",
                "src.supprofile.qualify", "src.supdoc.verify", "src.contract.sign");
        return List.of(
                new Seed("PROCUREMENT_USER", "Procurement user", "Sourcing, purchasing and invoice verification; cannot approve or release (see Approver)",
                        p -> ((p.module().equals("src") || p.module().equals("mm")) && !approvals.contains(p.code()) && !p.code().startsWith("src.portal.") && !p.code().equals("mm.move.post") && !p.code().equals("mm.gr.post") && !p.code().startsWith("mm.matplant.")
                                || (p.module().equals("wm") && p.action().equals("read")) || p.code().equals("wm.module.access") || p.code().equals("wm.binstock.read")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("ai.copilot.use") || p.code().equals("fi.open_item.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read"))),
                new Seed("APPROVER", "Approver", "Decides approval requests at level 1 (orders, invoices, awards, contracts, payment runs); approves requisitions and supplier registrations",
                        p -> approvals.contains(p.code()) || p.code().equals("workflow.approval.level1") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("workflow.request.read") || p.code().equals("ai.copilot.use")
                                || p.code().equals("sd.order.credit_release")
                                || ((p.module().equals("src") || p.module().equals("mm") || p.module().equals("wm") || p.module().equals("sd") || p.module().equals("masterdata")) && !p.code().startsWith("src.portal.") && !p.code().startsWith("sd.portal.") && (p.action().equals("read") || p.action().equals("access")))),
                new Seed("SUPPLIER_PORTAL", "Supplier portal (external)", "External supplier login: sees only its own events, auctions, orders, invoices and scorecard through the supplier portal; holds no internal permission",
                        p -> p.code().startsWith("src.portal.")),
                new Seed("CUSTOMER_PORTAL", "Customer portal (external)", "External customer login: sees only its own orders, delivery tracking, invoices, account status and service tickets through the customer portal; holds no internal permission",
                        p -> p.code().startsWith("sd.portal.")),
                new Seed("WAREHOUSE_USER", "Warehouse user", "Goods receipts, bins, putaway and picking, stock, material movements",
                        p -> p.module().equals("wm") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read") || p.code().equals("mm.matdoc.read") || p.code().equals("mm.po.read")
                                || p.code().startsWith("mm.gr.") || p.code().startsWith("mm.move.") || p.code().equals("mm.po.convert") || p.code().equals("documents.flow.read") || p.code().equals("mm.matplant.read")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("ai.copilot.use")),
                new Seed("SALES_USER", "Sales user", "CRM (leads, opportunities, tickets, campaigns), quotations, orders, deliveries, billing, returns and pricing; cannot release a credit block (see Approver) or maintain credit profiles",
                        p -> p.module().equals("crm") || (p.module().equals("sd") && !p.code().equals("sd.order.credit_release") && !p.code().startsWith("sd.portal.")) || p.code().equals("fi.open_item.read") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read")
                                || p.code().equals("wm.module.access") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use")
                                || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("PRODUCT_ENGINEER", "Product engineer", "Bills of material, routings and engineering changes (release and implement); where-used and impact analysis",
                        p -> p.module().equals("plm") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || p.code().equals("mm.module.access")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("pp.module.access") || p.code().equals("pp.prodorder.read") || p.code().equals("pp.planorder.read")),
                new Seed("PRODUCTION_USER", "Production planner", "MRP, planned and production orders, issue, confirmation, receipt, completion and settlement; reads the product master, stock and quality lots",
                        p -> p.module().equals("pp") || (p.module().equals("plm") && p.action().equals("read")) || p.code().equals("plm.module.access") || p.code().equals("plm.whereused.read") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read")
                                || p.code().equals("mm.pr.read") || p.code().equals("mm.pr.create") || p.code().equals("mm.po.read") || p.code().equals("sd.module.access") || p.code().equals("sd.order.read") || p.code().equals("qm.module.access") || p.code().equals("qm.insplot.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("QUALITY_USER", "Quality inspector", "Inspection plans, lots, results, usage decision and non-conformance reports",
                        p -> p.module().equals("qm") || p.code().equals("mm.module.access") || p.code().equals("mm.gr.read") || p.code().equals("mm.po.read") || p.code().equals("pp.module.access") || p.code().equals("pp.prodorder.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("CONTROLLER", "Controller", "Cost-centre actuals, allocation cycles and runs, standard cost estimates and variance analysis; reads production and the product master",
                        p -> p.module().equals("co") || (p.module().equals("plm") && p.action().equals("read")) || p.code().equals("plm.module.access") || (p.module().equals("pp") && p.action().equals("read")) || p.code().equals("pp.module.access")
                                || p.code().equals("fi.module.access") || (p.module().equals("fi") && p.action().equals("read")) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("MAINTENANCE_USER", "Maintenance planner", "Equipment, maintenance plans, notifications and orders including spare-part issue and labour; cost report; reads stock and the product master",
                        p -> p.module().equals("pm") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("PROJECT_MANAGER", "Project manager", "Projects, WBS budgets and cost bookings; cannot release an over-budget booking (that is a separate permission)",
                        p -> (p.module().equals("ps") && !p.code().equals("ps.pscost.override")) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("HR_USER", "HR administrator", "Employees, leave requests and timesheets, organisation chart and leave balances (no payroll)",
                        p -> p.module().equals("hcm") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use")),
                new Seed("EMPLOYEE", "Employee (self-service)", "Own profile, leave and timesheets, goals, check-ins, feedback, self-assessment, learning, surveys and own statements; sees only own records",
                        p -> ESS.contains(p.code()) || p.code().equals("workflow.inbox.read") || p.code().equals("ai.copilot.use")),
                new Seed("MANAGER", "Manager (self-service)", "Everything an employee has, plus deciding leave and timesheets of the team, goals, assessments, compensation worksheets for the team, requisitions, interviews and scorecards; sees own and team records only",
                        p -> ESS.contains(p.code()) || MANAGER_EXTRA.contains(p.code()) || p.code().equals("workflow.inbox.read") || p.code().equals("ai.copilot.use")),
                new Seed("CONFIG_MANAGER", "Configuration manager", "Maintains organisation, master data, number ranges and configuration",
                        p -> cfgModules.contains(p.module()) || p.code().equals(IamPermissions.ADMIN_CONSOLE)
                                || p.code().equals("audit.event.read") || p.code().startsWith("fi.determination.") || p.code().startsWith("fi.company.")
                                || p.code().equals("fi.account.assign") || p.code().startsWith("mm.matplant.")
                                || p.code().matches("(mm|wm|src|fi|sd|crm|plm|pp|co|hcm|qm)\\.(auditprofile|leavetype|holiday|onboardingtask|talentpool|hrrule|reviewtemplate|competency|rolecompetency|course|compliancerule|paygrade|shift|valuationclass|storagetype|category|assetclass|creditprofile|dunningprocedure|dunninglevel|vendorblock|quota|pipelinestage|slapolicy|workcentre|mrpparam|ccassignment|clause|ctemplate|supdoctype|countryrisk)\\..*")),
                new Seed("FINANCE_USER", "Finance user", "Posts and reports in Finance; read access to master data",
                        p -> p.code().equals("fi.module.access") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || (p.module().equals("fi") && !fiConfig.contains(p.code()) && !fiHeldBack.contains(p.code())) || p.code().equals("ai.copilot.use")
                                || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("FINANCE_VIEWER", "Finance viewer", "Read-only Finance and reports",
                        p -> (p.module().equals("fi") && p.action().equals("read")) || p.code().equals("ai.copilot.use")),
                new Seed("AUDITOR", "Auditor", "Read-only access across modules including the audit trail",
                        p -> p.action().equals("read") || p.code().endsWith(".module.access") || p.code().equals(IamPermissions.ADMIN_CONSOLE) || p.code().equals("hcm.scope.all")));
    }

    @Transactional
    public void sync() {
        Map<String, PermissionDef> catalogue = new TreeMap<>();
        for (PermissionProvider pp : providers) {
            for (PermissionDef d : pp.permissions()) {
                PermissionDef prev = catalogue.put(d.code(), d);
                if (prev != null) throw new IllegalStateException("Permission declared twice: " + d.code());
            }
        }
        store.upsertPermissions(new ArrayList<>(catalogue.values()));

        if (store.role(IamService.ADMIN_ROLE).isEmpty()) {
            store.insertRole(new IamStore.Role(IamService.ADMIN_ROLE, "Administrator", "Holds every permission (maintained automatically)", true));
        }
        store.setRolePermissions(IamService.ADMIN_ROLE, new TreeSet<>(catalogue.keySet()));

        for (Seed s : seeds()) {
            if (store.role(s.code()).isPresent()) continue;
            store.insertRole(new IamStore.Role(s.code(), s.name(), s.description(), false));
            store.setRolePermissions(s.code(), new TreeSet<>(catalogue.values().stream().filter(s.selector())
                    .map(PermissionDef::code).toList()));
        }
    }
}
