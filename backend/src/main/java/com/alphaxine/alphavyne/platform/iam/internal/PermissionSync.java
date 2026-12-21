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
    private static final java.util.Set<String> ESS = java.util.Set.of("hcm.module.access", "calendar.calendar.use", "hcm.self.read", "hcm.inbox.read", "hcm.orgchart.read", "hcm.leavebalance.read", "hcm.employee.read", "hcm.position.read",
            "hcm.leaverequest.read", "hcm.leaverequest.create", "hcm.leaverequest.submit", "hcm.timesheet.read", "hcm.timesheet.create", "hcm.timesheet.submit", "hcm.task.read", "hcm.task.complete",
            "hcm.goal.read", "hcm.goal.create", "hcm.checkin.read", "hcm.checkin.create", "hcm.feedback.read", "hcm.feedback.create", "hcm.rcycle.read", "hcm.review.read", "hcm.review.create", "hcm.review.self",
            "hcm.cassess.read", "hcm.cassess.create", "hcm.idp.read", "hcm.idp.create", "hcm.enrolment.read", "hcm.enrolment.create", "hcm.session.read", "hcm.survey.read", "hcm.survey.respond",
            "hcm.empdoc.read", "hcm.jobhistory.read", "hcm.onboarding.read", "hcm.statement.read", "hcm.equity.read", "hcm.salary.read", "hcm.cplan.read", "hcm.succession.read",
            // gap wave B1/B2 self-service (switch-gated and row-filtered: people see and change only their own records)
            "hcm.attendance.read", "hcm.attreg.read", "hcm.attreg.create", "hcm.compoff.read", "hcm.compoff.create", "hcm.policy.read", "hcm.policyack.read", "hcm.policyack.acknowledge", "hcm.announcement.read", "hcm.hrcase.read", "hcm.hrcase.create",
            "hcm.trainreq.read", "hcm.trainreq.create", "hcm.learnplan.read", "hcm.fb360.read", "hcm.fb360resp.read", "hcm.fb360resp.create", "hcm.referral.read", "hcm.referral.create", "hcm.empcontact.read", "hcm.empcontact.create", "hcm.empcontact.update",
            "hcm.dependant.read", "hcm.dependant.create", "hcm.dependant.update", "hcm.empbank.read", "hcm.empbank.create", "hcm.empbank.update", "hcm.consent.read", "hcm.consent.create", "hcm.dsar.read", "hcm.dsar.create", "hcm.grievance.read", "hcm.grievance.create",
            // wave A1 self-service (row-filtered to own and team records; HR-only actions such as hcm.resignation.hr and hcm.leaveadjustment.apply are not given)
            "hcm.resignation.read", "hcm.resignation.create", "hcm.resignation.update", "hcm.resignation.submit", "hcm.leave_adjustment.read",
            "hcm.formsub.read", "hcm.formsub.create", "hcm.travelreq.read", "hcm.travelreq.create", "hcm.benefitenrol.read", "hcm.benefitenrol.create", "hcm.empasset.read", "hcm.directory.read", "hcm.celebrations.read", "hcm.mentorship.read");
    private static final java.util.Set<String> MANAGER_EXTRA = java.util.Set.of("hcm.resignation.decide", "hcm.attreg.approve", "hcm.compoff.approve", "hcm.trainreq.approve", "hcm.travelreq.approve", "hcm.pip.read", "hcm.pip.create", "hcm.pip.close", "hcm.projfeedback.read", "hcm.projfeedback.create",
            "hcm.attendancereport.read", "hcm.performanceinputs.read", "hcm.mentoring.match", "hcm.reportline.read", "hcm.assignment.read", "hcm.learnplan.create", "hcm.leaverequest.decide", "hcm.timesheet.decide", "hcm.goal.activate", "hcm.review.manager", "hcm.idp.activate", "hcm.enrolment.update",
            "hcm.ccycle.read", "hcm.cplan.create", "hcm.cplan.submit", "hcm.compbudget.read", "hcm.requisition.read", "hcm.requisition.create", "hcm.requisition.submit", "hcm.candidate.read", "hcm.application.read",
            "hcm.interview.read", "hcm.interview.create", "hcm.scorecard.read", "hcm.scorecard.create", "hcm.scorecard.submit", "hcm.task.update");

    /**
     * Dashboard role views (A-825, WP-14): the READ permissions each tile of the view needs (see frontend/src/dashboards/widgets.jsx). Publishing a layout is a separate permission held only by
     * PMO_ADMIN (and ADMIN); CONTROLLER is excluded on purpose (publishing a shared layout is a communications act, not an accounting one).
     */
    public static final Set<String> PMO_READS = Set.of("ps.module.access", "ps.labourcost.read", "ps.portfolio.read", "ps.project.read", "ps.budget.read", "ps.wip.read", "ps.reconciliation.read", "hcm.labour.read", "hcm.analytics.read", "workflow.inbox.read", "documents.flow.read");
    public static final Set<String> DELIVERY_HEAD_READS = Set.of("ps.module.access", "ps.labourcost.read", "ps.portfolio.read", "ps.project.read", "ps.budget.read", "hcm.labour.read", "hcm.analytics.read", "hcm.workforce.read", "workflow.inbox.read", "documents.flow.read");
    public static final Set<String> FINANCE_VIEW_READS = Set.of("fi.report.read", "fi.open_item.read", "fi.treasury.read", "fi.integrity.read", "fi.reconciliation.read", "ps.module.access", "ps.portfolio.read", "ps.reconciliation.read", "workflow.inbox.read");
    /** A-802: the read-only DPO role holds exactly these two permissions (no write, no module access). */
    public static final Set<String> DPO_READS = Set.of("mail.log.read", "audit.event.read");
    public static final String PMO_ADMIN_EXTRA = "co.dashboard.publish";
    /** Gap wave 1: permissions that override a control, create master data or change who may do what. Held back from the module starter roles; an administrator grants them deliberately (A-1700..A-1770). */
    public static final Set<String> W1_HELD_BACK = Set.of("sd.auth.all", "crm.lead.create_customer", "crm.automation.override", "sd.order.line_block", "co.costrun.release", "fi.accountcontrol.update", "fi.accountgroup.update", "fi.reportschedule.update");
    /** Gap wave 1: the decisions of the sales and controlling chains belong to the approver (maker-checker): releasing a cost estimate, blocking or rejecting an order line, overriding a CRM automation block. */
    public static final Set<String> W1_APPROVER = Set.of("co.costrun.release", "sd.order.line_block", "crm.automation.override");
    /** Gap wave 1: the configuration of account blocking, account groups and the report schedule belongs to the configuration manager. */
    public static final Set<String> W1_CONFIG = Set.of("fi.accountcontrol.update", "fi.accountgroup.update", "fi.reportschedule.update");

    /** Gap wave 2 (A-1900..A-1979): permissions that post to the ledger, mass-change master data, erase or export personal data or reverse a posted movement. Held back from the module starter roles (ADMIN holds them): an administrator grants them deliberately. */
    public static final Set<String> W2_HELD_BACK = Set.of("fi.account.massupdate", "fi.bankstmt.postrules", "fi.grirproposal.post", "fi.ecl.post", "fi.overdueinterest.invoice", "fi.custinvoice.post", "crm.subject.erase", "crm.subject.export", "sd.delivery.reverse_gi", "ps.pses.book", "src.bidsecurity.forfeit");
    /** Gap wave 2: the second pair of eyes (credit limit change, commission statement, physical count difference, service entry sheet) belongs to the approver, never to the role that prepares the document (maker-checker; the services also refuse self-approval). */
    public static final Set<String> W2_APPROVER = Set.of("sd.creditcase.approve", "sd.commission.approve", "mm.count.approve", "ps.pses.approve");

    /** Platform wave 1: permissions that read personal data, end sessions, erase, publish for everybody or change who may do what. Held back from the starter roles (ADMIN holds them): an administrator grants them deliberately (A-1800..A-1812). */
    public static final Set<String> W1P_HELD_BACK = Set.of("privacy.subject.read", "privacy.subject.erase", "privacy.retention.run", "privacy.tag.update", "ops.log.manage", "iam.composite.update", "iam.groupmap.update", "iam.recert.manage", "iam.session.revoke", "iam.setting.publish", "masterdata.change.approve");
    /** Platform wave 1: the read side of the Admin Console pages and the maintenance of calendars and output rules belong to the configuration manager. */
    public static final Set<String> W1P_CONFIG = Set.of("ops.log.read", "ops.denial.read", "ops.jobvariant.manage", "iam.explain.read", "iam.useractivity.read", "iam.composite.read", "iam.groupmap.read", "iam.recert.read", "iam.session.read",
            "privacy.inventory.read", "privacy.tag.read", "privacy.retention.read", "calendar.calendar.read", "calendar.calendar.update", "calendar.calendar.use", "calendar.calendarday.read", "calendar.calendarday.update",
            "iam.uitext.read", "iam.uitext.update", "iam.mastertext.read", "iam.mastertext.update", "notify.output.resolve", "notify.outputrule.read", "notify.outputrule.update", "masterdata.change.read");
    /** Platform wave 1: the second pair of eyes (partner change requests, access-review decisions) belongs to the approver and to managers (maker-checker: never the requester or the subject, enforced in the services). */
    public static final Set<String> W1P_APPROVER = Set.of("masterdata.change.approve", "iam.recert.review");

    /** Platform wave 2 (A-2000..A-2015): permissions that provision users from outside, run the bank-account encryption migration, manage webhooks, inbound channels, legal holds, service accounts, emergency access and the document store, read the read-access log or pull the BI feed. Held back from every starter role (ADMIN holds them): an administrator grants them deliberately. The translation permissions (iam.uitext.*, iam.mastertext.*) are in W1P_CONFIG and go to the configuration manager. */
    public static final Set<String> W2P_HELD_BACK = Set.of("iam.scim.provision", "hcm.bankencrypt.run", "privacy.readlog.read", "privacy.readlog.review", "privacy.legalhold.read", "privacy.legalhold.manage", "iam.svcaccount.read", "iam.svcaccount.manage",
            "iam.firefighter.request", "iam.firefighter.approve", "iam.firefighter.review", "iam.firefighter.read", "documents.dms.manage", "events.webhook.read", "events.webhook.manage", "events.inbound.read", "events.inbound.manage", "events.inbound.post", "records.feed.read");

    /** Gap wave 4 (PM, PLM, WM; approvals A-2540..A-2639): loading opening bin stock, replacing a component across many BOMs and the maintenance order settlement run are admin-only until the customer assigns them (A-2560, A-2580, A-2542; the integrator added pm.w4.settlerun because A-2542 says admin only). */
    public static final Set<String> W4_HELD_BACK = Set.of("wm.binstock.import", "plm.w4.bommass", "pm.w4.settlerun");

    /**
     * Gap wave 3 (A-2108..A-2292): permissions that move money (bank payment files, virtual accounts, payroll journal, netting, advance refund), post across companies or ledgers, retire or impair assets, commit statutory figures, archive or send
     * mail from Finance, post period-end runs of Controlling and Projects (overhead, payroll cost, work in progress, price change, intercompany recharge, settlement), revalue stock, load opening GR/IR, invoice or reverse a down payment,
     * or read personal-data registers (consents, privacy requests, the archive). Held back from every starter role (ADMIN holds them): an administrator grants them deliberately. Controlling and Projects keep the rule maintenance and the
     * posting of a run apart (the notes of the branch ask for it).
     */
    public static final Set<String> W3_HELD_BACK = Set.of("fi.payfile.generate", "fi.payfile.status", "fi.virtualaccount.run", "fi.payrolljrn.post", "fi.ccjournal.post", "fi.netting.post", "fi.advreceipt.refund", "fi.ledgeradj.post", "fi.statutory.commit", "fi.taxblock.commit",
            "fi.archive.create", "fi.mail.send", "fi.assetretire.post", "fi.assetimpair.post",
            "co.overheadrun.post", "co.overheadrun.reverse", "co.payrollcosttransfer.post", "co.payrollcosttransfer.reverse", "co.wiprun.post", "co.wiprun.reverse", "co.pricechange.post", "co.pricechange.reverse", "co.icrecharge.post", "co.icrecharge.reverse", "co.copaline.reverse", "co.copa.transfer", "co.hierarchy.masschange",
            "ps.pssettlement.post", "ps.pssettlement.reverse", "ps.psoverhead.post", "ps.psoverhead.reverse",
            "mm.openload.post", "mm.openload.cancel", "mm.revaluation.post", "mm.receiptcost.post", "mm.catmove.reverse", "sd.downpayment.invoice", "sd.downpayment.reverse",
            "audit.event.export", "privacy.consent.read", "privacy.consent.withdraw", "privacy.privacyreq.read", "privacy.privacyreq.handle", "privacy.docs.access", "privacy.request.report", "documents.archive.read");
    /** Gap wave 3: the second pair of eyes (credit memo on a billing plan, supplier change request) belongs to the approver, never to the role that prepares the document (maker-checker). */
    public static final Set<String> W3_APPROVER = Set.of("ps.billplan.confirmcredit", "src.supplier_change.approve", "src.supplier_change.verify");
    /** Gap wave 3: the maintenance of accounting and costing rules (depreciation areas and rules, ledgers, elimination, statutory rules, payment file formats, overhead, payroll map, intercompany agreements, settlement rules and profiles) belongs to the configuration manager, apart from the role that posts. */
    public static final Set<String> W3_CONFIG = Set.of("fi.accountcurrencies.update", "fi.accountingprinciples.update", "fi.assetareas.update", "fi.depareas.update", "fi.depmethods.update", "fi.deprules.update", "fi.eliminationrules.update", "fi.equitycomponents.update", "fi.gsthistory.update",
            "fi.icclearing.update", "fi.leaserates.update", "fi.ledgergroups.update", "fi.ledgers.update", "fi.mailtemplates.update", "fi.payfileformats.update", "fi.registers.update", "fi.statutoryrules.update", "fi.taxblocks.update", "fi.taxblockyears.update", "fi.tdscredits.update", "fi.virtualaccounts.update",
            "co.overheadrule.update", "co.payrollmap.update", "co.icagreement.update", "co.pacharacteristic.update", "co.paconcern.update", "co.paderivation.update", "co.pavaluefield.update", "ps.settlementprofile.update", "ps.settlementrule.update");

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
        Set<String> fiHeldBack = Set.of("fi.year_end.close", "fi.vendorbankchange.apply");   // A-1302: verifying vendor bank details is granted deliberately
        // Procure-to-pay starter roles. Buyers cannot approve what they create (maker-checker): approvals and releases belong to the approver role.
        // Direct approvals (no chain involved) belong to the approver role. Actions that go through an approval chain (release an order, award, activate a contract,
        // release a blocked invoice) are triggered by the buyer and decided by someone holding the chain's level permission (workflow.approval.level1).
        // A-1301: memo approval and release belong to the approver; posting and reversing revenue recognition and activating a revenue contract belong to Finance (the project manager prepares, never posts).
        Set<String> memoDecide = Set.of("sd.billreq.approve", "sd.billreq.release");
        // wave B1: execution of allocation cycles and period runs and the activation of a forecast change the books or the figures management reads: held back from the project manager, given to the controller
        Set<String> PM_HELD_BACK = Set.of("ps.psactalloc.execute", "ps.psperiodrun.execute", "ps.forecast.activate");
        Set<String> revenueFinance = Set.of("ps.rarun.post", "ps.rarun.reverse", "ps.rarun.calculate", "ps.rarun.cancel", "ps.revcontract.activate", "ps.revcontract.close", "ps.revcontract.progress", "ps.rarun.read", "ps.revcontract.read", "ps.billrun.read", "ps.module.access");
        Set<String> approvals = Set.of("mm.pr.approve", "mm.iv.cancel", "mm.gr.reverse", "src.supplier_reg.approve",
                "src.supprofile.qualify", "src.supdoc.verify", "src.contract.sign",
                "mm.ses.accept", "src.splitaward.execute", "src.contract.amend", "src.supcar.verify");
        return List.of(
                new Seed("PROCUREMENT_USER", "Procurement user", "Sourcing, purchasing and invoice verification; cannot approve or release (see Approver)",
                        p -> ((p.module().equals("src") || p.module().equals("mm")) && !approvals.contains(p.code()) && !p.code().startsWith("src.portal.") && !p.code().equals("mm.move.post") && !p.code().equals("mm.gr.post") && !p.code().startsWith("mm.matplant.") && !W2_HELD_BACK.contains(p.code()) && !W2_APPROVER.contains(p.code()) && !W3_HELD_BACK.contains(p.code()) && !W3_APPROVER.contains(p.code()) && !p.code().equals("mm.count.post")
                                || (p.module().equals("wm") && p.action().equals("read")) || p.code().equals("wm.module.access") || p.code().equals("wm.binstock.read")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("ai.copilot.use") || p.code().equals("fi.open_item.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read"))),
                new Seed("APPROVER", "Approver", "Decides approval requests at level 1 (orders, invoices, awards, contracts, payment runs); approves requisitions and supplier registrations; sends a released purchase order to the vendor (A-789)",
                        p -> approvals.contains(p.code()) || W1_APPROVER.contains(p.code()) || W1P_APPROVER.contains(p.code()) || W2_APPROVER.contains(p.code()) || W3_APPROVER.contains(p.code()) || p.code().equals("mm.po.send") || p.code().equals("workflow.approval.level1") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("workflow.request.read") || p.code().equals("ai.copilot.use")
                                || p.code().equals("sd.order.credit_release") || memoDecide.contains(p.code())
                                || ((p.module().equals("src") || p.module().equals("mm") || p.module().equals("wm") || p.module().equals("sd") || p.module().equals("masterdata")) && !p.code().startsWith("src.portal.") && !p.code().startsWith("sd.portal.") && (p.action().equals("read") || p.action().equals("access")))),
                new Seed("SUPPLIER_PORTAL", "Supplier portal (external)", "External supplier login: sees only its own events, auctions, orders, invoices and scorecard through the supplier portal; holds no internal permission",
                        p -> p.code().startsWith("src.portal.")),
                new Seed("CUSTOMER_PORTAL", "Customer portal (external)", "External customer login: sees only its own orders, delivery tracking, invoices, account status and service tickets through the customer portal; holds no internal permission",
                        p -> p.code().startsWith("sd.portal.")),
                new Seed("WAREHOUSE_USER", "Warehouse user", "Goods receipts, bins, putaway and picking, stock, material movements",
                        p -> (p.module().equals("wm") && !W4_HELD_BACK.contains(p.code())) || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read") || p.code().equals("mm.matdoc.read") || p.code().equals("mm.po.read")
                                || p.code().startsWith("mm.gr.") || p.code().startsWith("mm.move.") || ((p.code().startsWith("mm.count.") || p.code().startsWith("mm.physcount.")) && !W2_APPROVER.contains(p.code())) || p.code().equals("mm.po.convert") || p.code().equals("documents.flow.read") || p.code().equals("mm.matplant.read")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("ai.copilot.use")),
                new Seed("SALES_USER", "Sales user", "CRM (leads, opportunities, tickets, campaigns), quotations, orders, deliveries, billing, returns and pricing; cannot release a credit block (see Approver) or maintain credit profiles",
                        p -> (p.module().equals("crm") && !W1_HELD_BACK.contains(p.code()) && !W2_HELD_BACK.contains(p.code())) || (p.module().equals("sd") && !W1_HELD_BACK.contains(p.code()) && !W2_HELD_BACK.contains(p.code()) && !W3_HELD_BACK.contains(p.code()) && !W2_APPROVER.contains(p.code()) && !p.code().equals("sd.order.credit_release") && !memoDecide.contains(p.code()) && !p.code().startsWith("sd.portal.")) || p.code().equals("fi.open_item.read") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read")
                                || p.code().equals("wm.module.access") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use")
                                || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("PRODUCT_ENGINEER", "Product engineer", "Bills of material, routings and engineering changes (release and implement); where-used and impact analysis",
                        p -> (p.module().equals("plm") && !W4_HELD_BACK.contains(p.code())) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || p.code().equals("mm.module.access")
                                || (p.module().equals("masterdata") && p.action().equals("read")) || p.code().equals("pp.module.access") || p.code().equals("pp.prodorder.read") || p.code().equals("pp.planorder.read")),
                new Seed("PRODUCTION_USER", "Production planner", "MRP, planned and production orders, issue, confirmation, receipt, completion and settlement; reads the product master, stock and quality lots",
                        p -> p.module().equals("pp") || (p.module().equals("plm") && p.action().equals("read")) || p.code().equals("plm.module.access") || p.code().equals("plm.whereused.read") || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read")
                                || p.code().equals("mm.pr.read") || p.code().equals("mm.pr.create") || p.code().equals("mm.po.read") || p.code().equals("sd.module.access") || p.code().equals("sd.order.read") || p.code().equals("qm.module.access") || p.code().equals("qm.insplot.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("QUALITY_USER", "Quality inspector", "Inspection plans, lots, results, usage decision and non-conformance reports",
                        p -> p.module().equals("qm") || p.code().equals("mm.module.access") || p.code().equals("mm.gr.read") || p.code().equals("mm.po.read") || p.code().equals("pp.module.access") || p.code().equals("pp.prodorder.read")
                                || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("CONTROLLER", "Controller", "Cost-centre actuals, allocation cycles and runs, standard cost estimates and variance analysis; reads production and the product master",
                        p -> (p.module().equals("co") && !W1_HELD_BACK.contains(p.code()) && !W3_HELD_BACK.contains(p.code()) && !W3_CONFIG.contains(p.code()) && !p.code().equals("co.dashboard.publish") && !p.code().equals("co.dashlayout.update")) || p.code().equals("ps.reconciliation.read") || PM_HELD_BACK.contains(p.code()) || (p.module().equals("plm") && p.action().equals("read")) || p.code().equals("plm.module.access") || (p.module().equals("pp") && p.action().equals("read")) || p.code().equals("pp.module.access")
                                || p.code().equals("fi.module.access") || (p.module().equals("fi") && p.action().equals("read")) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("MAINTENANCE_USER", "Maintenance planner", "Equipment, maintenance plans, notifications and orders including spare-part issue and labour; cost report; reads stock and the product master",
                        p -> (p.module().equals("pm") && !W4_HELD_BACK.contains(p.code())) || p.code().equals("mm.module.access") || p.code().equals("mm.stock.read") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("PROJECT_MANAGER", "Project manager", "Projects, WBS budgets and cost bookings; cannot release an over-budget booking (that is a separate permission)",
                        p -> (p.module().equals("ps") && !p.code().equals("ps.pscost.override") && !PM_HELD_BACK.contains(p.code()) && !W2_HELD_BACK.contains(p.code()) && !W2_APPROVER.contains(p.code()) && !W3_HELD_BACK.contains(p.code()) && !W3_APPROVER.contains(p.code()) && !W3_CONFIG.contains(p.code()) && !(revenueFinance.contains(p.code()) && !p.code().endsWith(".read") && !p.code().equals("ps.module.access"))) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use") || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("HR_USER", "HR administrator", "Employees, leave requests and timesheets, organisation chart and leave balances (no payroll)",
                        p -> (p.module().equals("hcm") && !W2P_HELD_BACK.contains(p.code())) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || p.code().equals("ai.copilot.use")),
                new Seed("EMPLOYEE", "Employee (self-service)", "Own profile, leave and timesheets, goals, check-ins, feedback, self-assessment, learning, surveys and own statements; sees only own records",
                        p -> ESS.contains(p.code()) || p.code().equals("workflow.inbox.read") || p.code().equals("ai.copilot.use")),
                new Seed("MANAGER", "Manager (self-service)", "Everything an employee has, plus deciding leave and timesheets of the team, goals, assessments, compensation worksheets for the team, requisitions, interviews and scorecards; sees own and team records only",
                        p -> ESS.contains(p.code()) || MANAGER_EXTRA.contains(p.code()) || p.code().equals("iam.recert.review") || p.code().equals("workflow.inbox.read") || p.code().equals("ai.copilot.use")),
                new Seed("CONFIG_MANAGER", "Configuration manager", "Maintains organisation, master data, number ranges and configuration",
                        p -> (cfgModules.contains(p.module()) && !W1P_HELD_BACK.contains(p.code())) || W1P_CONFIG.contains(p.code()) || p.code().equals(IamPermissions.ADMIN_CONSOLE)
                                || p.code().equals("audit.event.read") || p.code().startsWith("fi.determination.") || p.code().startsWith("fi.company.")
                                || p.code().equals("fi.account.assign") || W1_CONFIG.contains(p.code()) || W3_CONFIG.contains(p.code()) || (p.action().equals("read") && W3_CONFIG.contains(p.code().replaceAll("\\.read$", ".update"))) || p.code().startsWith("mm.matplant.")
                                || p.code().matches("(mm|wm|src|fi|sd|crm|plm|pp|co|hcm|qm)\\.(auditprofile|leavetype|holiday|onboardingtask|talentpool|hrrule|reviewtemplate|competency|rolecompetency|course|compliancerule|paygrade|shift|valuationclass|storagetype|category|assetclass|creditprofile|dunningprocedure|dunninglevel|vendorblock|quota|pipelinestage|slapolicy|workcentre|mrpparam|ccassignment|clause|ctemplate|supdoctype|countryrisk)\\..*")),
                new Seed("FINANCE_USER", "Finance user", "Posts and reports in Finance; read access to master data",
                        p -> p.code().equals("fi.module.access") || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read") || (p.module().equals("fi") && !fiConfig.contains(p.code()) && !fiHeldBack.contains(p.code()) && !W1_HELD_BACK.contains(p.code()) && !W2_HELD_BACK.contains(p.code()) && !W3_HELD_BACK.contains(p.code()) && !W3_CONFIG.contains(p.code())) || p.code().equals("ai.copilot.use")
                                || (p.module().equals("masterdata") && p.action().equals("read"))),
                new Seed("REVENUE_ACCOUNTANT", "Revenue accountant", "Revenue recognition (A-1301): calculates, posts and reverses results analysis runs, activates and closes revenue contracts, sees billing runs; works with the project managers who prepare the contracts; posts nothing else",
                        p -> revenueFinance.contains(p.code()) || p.code().equals("workflow.inbox.read") || p.code().equals("documents.flow.read")),
                new Seed("FINANCE_VIEWER", "Finance viewer", "Read-only Finance and reports",
                        p -> (p.module().equals("fi") && p.action().equals("read")) || p.code().equals("ai.copilot.use")),
                new Seed("DPO", "Data protection officer (read-only)", "Reads the mail delivery log and the audit trail; holds no other permission and can change nothing (A-802, DPDP)",
                        p -> DPO_READS.contains(p.code())),
                new Seed("PMO", "PMO (dashboard view)", "Role dashboard of the PMO: portfolio health, margin, billing, utilisation and the project-to-ledger reconciliation; read-only, cannot publish a layout",
                        p -> PMO_READS.contains(p.code())),
                new Seed("DELIVERY_HEAD", "Delivery Head (dashboard view)", "Role dashboard of the Delivery Head: utilisation, headcount, contract expiries and project health; read-only; sees the unallocated timesheet warnings",
                        p -> DELIVERY_HEAD_READS.contains(p.code())),
                new Seed("FINANCE_VIEW", "Finance view (dashboard)", "Role dashboard of Finance: revenue, receivables, payables, cash, project billing and the reconciliations; read-only",
                        p -> FINANCE_VIEW_READS.contains(p.code())),
                new Seed("PMO_ADMIN", "PMO administrator (dashboard publisher)", "Everything the PMO view reads, plus publishing and withdrawing the layout of a role dashboard (co.dashboard.publish)",
                        p -> PMO_READS.contains(p.code()) || p.code().equals(PMO_ADMIN_EXTRA)),
                new Seed("AUDITOR", "Auditor", "Read-only access across modules including the audit trail",
                        p -> (p.action().equals("read") && !W1P_HELD_BACK.contains(p.code()) && !W2P_HELD_BACK.contains(p.code()) && !W3_HELD_BACK.contains(p.code())) || p.code().endsWith(".module.access") || p.code().equals(IamPermissions.ADMIN_CONSOLE) || p.code().equals("hcm.scope.all")));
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
