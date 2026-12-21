package com.alphaxine.alphavyne.platform.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.internal.PermissionSync;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryIamStore;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave 9 role seeds over the REAL permission catalogue: A-789 (PO send), A-802 (DPO), A-823 (reconciliation read), A-825 (dashboard roles and publish). */
class Wave9RoleSeedTest {
    private InMemoryIamStore synced() throws Exception {
        List<PermissionProvider> providers = new ArrayList<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!PermissionProvider.class.isAssignableFrom(c) || c.isInterface() || Modifier.isAbstract(c.getModifiers()) || c.isAnonymousClass() || c.isSynthetic()) continue;
            providers.add((PermissionProvider) c.getDeclaredConstructor().newInstance());
        }
        InMemoryIamStore store = new InMemoryIamStore();
        new PermissionSync(store, providers).sync();
        return store;
    }

    @Test void poSendIsHeldByPurchasingAndThePoApprover() throws Exception {
        var rp = synced().rolePermissions();
        assertTrue(rp.get("PROCUREMENT_USER").contains("mm.po.send"), "PROCUREMENT_USER is the purchasing role of the seed");
        assertTrue(rp.get("APPROVER").contains("mm.po.send"), "APPROVER is the PO approver role of the seed");
        assertFalse(rp.get("SALES_USER").contains("mm.po.send"));
        assertFalse(rp.get("FINANCE_VIEWER").contains("mm.po.send"));
    }

    @Test void theDpoRoleIsReadOnlyAndHoldsExactlyTheMailLogAndAuditRead() throws Exception {
        var rp = synced().rolePermissions();
        assertEquals(Set.of("mail.log.read", "audit.event.read"), rp.get("DPO"));
        assertTrue(rp.get("ADMIN").contains("mail.log.read") && rp.get("AUDITOR").contains("mail.log.read"), "ADMIN and AUDITOR keep reading the mail log");
        for (String p : rp.get("DPO")) assertTrue(p.endsWith(".read"), p);
    }

    @Test void reconciliationReadGoesToTheControllerAndThePmo() throws Exception {
        var rp = synced().rolePermissions();
        assertTrue(rp.get("CONTROLLER").contains("ps.reconciliation.read"));
        assertTrue(rp.get("PMO").contains("ps.reconciliation.read"));
        assertFalse(rp.get("DELIVERY_HEAD").contains("ps.reconciliation.read"));
        assertFalse(rp.get("PROCUREMENT_USER").contains("ps.reconciliation.read"));
    }

    @Test void theFourDashboardViewRolesAreSeededWithReadsOnlyAndPublishIsPmoAdminAndAdminOnly() throws Exception {
        var store = synced();
        var rp = store.rolePermissions();
        for (String role : List.of("PMO", "DELIVERY_HEAD", "PROJECT_MANAGER", "FINANCE_VIEW", "PMO_ADMIN")) assertTrue(store.role(role).isPresent(), role);
        for (String role : List.of("PMO", "DELIVERY_HEAD", "FINANCE_VIEW")) for (String p : rp.get(role)) assertTrue(p.endsWith(".read") || p.endsWith(".access"), role + " must be read-only: " + p);
        // the tiles of each view are reachable with the role's permissions (the view's own entry permission is held)
        assertTrue(rp.get("PMO").contains("ps.portfolio.read") && rp.get("PMO").contains("hcm.labour.read") && rp.get("PMO").contains("ps.reconciliation.read"));
        assertTrue(rp.get("DELIVERY_HEAD").containsAll(Set.of("ps.portfolio.read", "hcm.labour.read", "hcm.analytics.read", "hcm.workforce.read")));
        assertTrue(rp.get("PROJECT_MANAGER").contains("ps.project.read") && rp.get("PROJECT_MANAGER").contains("ps.portfolio.read"));
        assertTrue(rp.get("FINANCE_VIEW").containsAll(Set.of("fi.report.read", "fi.open_item.read", "fi.treasury.read", "fi.integrity.read", "ps.reconciliation.read")));
        // publish: ADMIN and PMO_ADMIN only
        List<String> holders = new ArrayList<>();
        for (var e : rp.entrySet()) if (e.getValue().contains("co.dashboard.publish")) holders.add(e.getKey());
        assertEquals(List.of("ADMIN", "PMO_ADMIN"), holders.stream().sorted().toList());
        assertFalse(rp.get("CONTROLLER").contains("co.dashboard.publish"), "the controller stays excluded from publish");
        assertTrue(rp.get("PMO_ADMIN").containsAll(rp.get("PMO")));
    }

    @Test void everyExplicitPermissionOfTheNewRolesExistsInTheCatalogue() throws Exception {
        var cat = PermissionLintTest.catalogue();
        for (Set<String> s : List.of(PermissionSync.PMO_READS, PermissionSync.DELIVERY_HEAD_READS, PermissionSync.FINANCE_VIEW_READS, PermissionSync.DPO_READS, Set.of(PermissionSync.PMO_ADMIN_EXTRA)))
            for (String p : s) assertTrue(cat.contains(p), "not in the catalogue: " + p);
    }

    /** Gap wave 1 (A-1700..A-1770): the permissions that override a control or decide go to the approver or the configuration manager, not to the module starter roles; the rest follows the module. */
    @Test void gapWave1PermissionsAreSeededToTheRightRoles() throws Exception {
        var rp = synced().rolePermissions();
        var cat = PermissionLintTest.catalogue();
        for (String p : PermissionSync.W1_HELD_BACK) assertTrue(cat.contains(p), p);
        for (String p : List.of("sd.auth.all", "crm.lead.create_customer")) for (String r : rp.keySet()) if (!r.equals("ADMIN")) assertFalse(rp.get(r).contains(p), p + " is for an administrator only: " + r);
        for (String p : PermissionSync.W1_APPROVER) { assertTrue(rp.get("APPROVER").contains(p), p); assertFalse(rp.get("SALES_USER").contains(p) || rp.get("CONTROLLER").contains(p), p + " is held back from its maker"); }
        for (String p : PermissionSync.W1_CONFIG) { assertTrue(rp.get("CONFIG_MANAGER").contains(p), p); assertFalse(rp.get("FINANCE_USER").contains(p), p); }
        assertTrue(rp.get("SALES_USER").containsAll(Set.of("sd.margin.read", "sd.inquiry.quote", "crm.kb.search", "crm.territory.read")));
        assertTrue(rp.get("PROCUREMENT_USER").containsAll(Set.of("mm.pr.import", "src.award.optimise", "src.rfq.technical_view", "src.supsurvey.submit", "src.costobjectspend.read")));
        assertTrue(rp.get("CONTROLLER").containsAll(Set.of("co.availability.read", "co.patarget.update", "co.scheduledrun.update")) && !rp.get("CONTROLLER").contains("co.costrun.release"));
        assertTrue(rp.get("FINANCE_USER").containsAll(Set.of("fi.icresolution.update", "fi.bankglitems.read")));
        assertTrue(rp.get("PROJECT_MANAGER").containsAll(Set.of("ps.pscontract.activate", "ps.budgetyear.update", "ps.resourcefinder.read")));
        assertTrue(rp.get("AUDITOR").contains("fi.reportschedule.read"));
    }

    /** Platform wave 1 (A-1800..A-1812): admin tools to the configuration manager, deliberate-grant permissions to ADMIN only, self-service calendar to the employee, second pair of eyes to the approver. */
    @Test void platformWave1PermissionsAreSeededByDutyAndRiskyOnesAreHeldBack() throws Exception {
        var rp = synced().rolePermissions();
        for (String p : PermissionSync.W1P_HELD_BACK) {
            assertTrue(rp.get("ADMIN").contains(p), "ADMIN holds " + p);
            for (String role : List.of("CONFIG_MANAGER", "AUDITOR", "EMPLOYEE", "HR_USER", "FINANCE_USER")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
        assertTrue(rp.get("CONFIG_MANAGER").containsAll(PermissionSync.W1P_CONFIG));
        assertTrue(rp.get("EMPLOYEE").contains("calendar.calendar.use") && rp.get("MANAGER").contains("calendar.calendar.use"));
        assertTrue(rp.get("APPROVER").contains("masterdata.change.approve") && rp.get("APPROVER").contains("iam.recert.review") && rp.get("MANAGER").contains("iam.recert.review"));
        assertFalse(rp.get("CONFIG_MANAGER").contains("masterdata.change.approve"), "maker-checker: the configuration manager maintains partners, the approver approves");
        assertTrue(rp.get("AUDITOR").contains("ops.log.read") && rp.get("AUDITOR").contains("privacy.inventory.read"));
    }

    /** Gap wave 2 (A-1900..A-1979): ledger-posting, mass-change, personal-data and reversal permissions are held back from the starter roles; the second pair of eyes goes to the approver; everything else follows the module roles. */
    @Test void gapWave2PermissionsAreSeededByDutyAndSensitiveOnesAreHeldBack() throws Exception {
        var rp = synced().rolePermissions();
        for (String p : PermissionSync.W2_HELD_BACK) {
            assertTrue(rp.get("ADMIN").contains(p), "ADMIN holds " + p);
            for (String role : List.of("FINANCE_USER", "CONTROLLER", "SALES_USER", "PROJECT_MANAGER", "PROCUREMENT_USER", "CONFIG_MANAGER", "AUDITOR", "APPROVER", "WAREHOUSE_USER")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
        for (String p : PermissionSync.W2_APPROVER) {
            assertTrue(rp.get("ADMIN").contains(p) && rp.get("APPROVER").contains(p), "APPROVER holds " + p);
            for (String role : List.of("SALES_USER", "PROJECT_MANAGER", "PROCUREMENT_USER", "WAREHOUSE_USER", "FINANCE_USER")) assertFalse(rp.get(role).contains(p), "maker-checker: " + role + " must not hold " + p);
        }
        assertTrue(rp.get("FINANCE_USER").containsAll(Set.of("fi.reportwriter.run", "fi.eclrate.update", "fi.bankpostingrule.update", "fi.custinvoice.create")), "finance prepares");
        assertTrue(rp.get("FINANCE_VIEWER").contains("fi.ecl.read") && rp.get("AUDITOR").contains("fi.grirproposal.read"));
        assertTrue(rp.get("CONTROLLER").containsAll(Set.of("co.planallocation.run", "co.settlementrule.update", "co.grouprollup.read")));
        assertTrue(rp.get("PROJECT_MANAGER").containsAll(Set.of("ps.pses.submit", "ps.assignment.update", "ps.orderbacklog.read")));
        assertTrue(rp.get("SALES_USER").containsAll(Set.of("sd.creditcase.submit", "sd.commission.build", "sd.rebate.settle", "crm.lead.intake", "crm.consent.optout")));
        assertTrue(rp.get("WAREHOUSE_USER").containsAll(Set.of("mm.count.start", "mm.count.finish", "mm.count.post")) && !rp.get("PROCUREMENT_USER").contains("mm.count.post"));
        assertTrue(rp.get("PROCUREMENT_USER").containsAll(Set.of("mm.msme.report", "src.guided.request", "src.bidsecurity.release", "mm.plan.requisitions")));
        assertTrue(rp.get("SUPPLIER_PORTAL").contains("src.portal.payments") && !rp.get("PROCUREMENT_USER").contains("src.portal.payments"));
        assertTrue(rp.get("CONFIG_MANAGER").contains("mm.matplant.masschange"));
    }

    /** Platform wave 2 (A-2000..A-2015): provisioning, field-encryption migration, webhook, legal-hold, emergency-access, read-log and BI-feed permissions are admin-only; translations go to the configuration manager. */
    @Test void platformWave2PermissionsAreHeldBackAndTranslationsGoToTheConfigurationManager() throws Exception {
        var rp = synced().rolePermissions();
        for (String p : PermissionSync.W2P_HELD_BACK) {
            assertTrue(rp.get("ADMIN").contains(p), "ADMIN holds " + p);
            for (String role : List.of("CONFIG_MANAGER", "AUDITOR", "HR_USER", "EMPLOYEE", "MANAGER", "FINANCE_USER", "APPROVER")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
        assertTrue(rp.get("CONFIG_MANAGER").containsAll(Set.of("iam.uitext.read", "iam.uitext.update", "iam.mastertext.read", "iam.mastertext.update")));
        assertTrue(rp.get("HR_USER").contains("hcm.offerlink.create"));
    }

    /** Gap wave 4 (PM, PLM, WM): opening bin stock and the mass replacement of a BOM component are admin-only; the plant maintenance, warehouse and product roles keep the rest of their module. */
    @Test void gapWave4PermissionsAreHeldBackAndTheModuleRolesKeepTheirRest() throws Exception {
        var rp = synced().rolePermissions();
        for (String p : PermissionSync.W4_HELD_BACK) {
            assertTrue(rp.get("ADMIN").contains(p), "ADMIN holds " + p);
            for (String role : List.of("WAREHOUSE_USER", "PRODUCT_ENGINEER", "MAINTENANCE_USER", "CONFIG_MANAGER", "AUDITOR", "APPROVER")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
        assertTrue(rp.get("WAREHOUSE_USER").containsAll(Set.of("wm.w4.report", "wm.w4.print", "wm.transferreq.plan", "wm.loading.confirm")));
        assertTrue(rp.get("PRODUCT_ENGINEER").containsAll(Set.of("plm.w4.report", "plm.w4.print", "plm.w4.bomcopy")));
        assertTrue(rp.get("MAINTENANCE_USER").containsAll(Set.of("pm.w4.report", "pm.w4.print", "pm.w4.capacity")));
    }

    /** Gap wave 3 (A-2108..A-2292): money-moving, period-end posting, stock revaluation and personal-data register permissions are admin-only; credit confirmation and supplier change decisions go to the approver; accounting and costing rules to the configuration manager. */
    @Test void gapWave3PermissionsAreHeldBackApprovedByTheApproverAndConfiguredByTheConfigurationManager() throws Exception {
        var rp = synced().rolePermissions();
        for (String p : PermissionSync.W3_HELD_BACK) {
            assertTrue(rp.get("ADMIN").contains(p), "ADMIN holds " + p);
            for (String role : List.of("FINANCE_USER", "CONTROLLER", "SALES_USER", "PROJECT_MANAGER", "PROCUREMENT_USER", "WAREHOUSE_USER", "CONFIG_MANAGER", "AUDITOR", "APPROVER", "HR_USER", "FINANCE_VIEWER")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
        for (String p : PermissionSync.W3_APPROVER) {
            assertTrue(rp.get("ADMIN").contains(p) && rp.get("APPROVER").contains(p), "APPROVER holds " + p);
            for (String role : List.of("SALES_USER", "PROJECT_MANAGER", "PROCUREMENT_USER", "WAREHOUSE_USER", "FINANCE_USER", "CONTROLLER")) assertFalse(rp.get(role).contains(p), "maker-checker: " + role + " must not hold " + p);
        }
        for (String p : PermissionSync.W3_CONFIG) {
            assertTrue(rp.get("ADMIN").contains(p) && rp.get("CONFIG_MANAGER").contains(p), "CONFIG_MANAGER holds " + p);
            for (String role : List.of("FINANCE_USER", "CONTROLLER", "PROJECT_MANAGER", "SALES_USER", "PROCUREMENT_USER")) assertFalse(rp.get(role).contains(p), "rules are maintained apart from posting: " + role + " must not hold " + p);
            assertTrue(rp.get("CONFIG_MANAGER").contains(p.replaceAll("\\.update$", ".read")), "the configuration manager can read what it maintains: " + p);
        }
        assertTrue(rp.get("FINANCE_USER").containsAll(Set.of("fi.auc.open", "fi.auc.post", "fi.auc.settle", "fi.lease.commence", "fi.lease.pay", "fi.deparearun.post", "fi.advreceipt.post", "fi.statutory.compute")), "finance prepares and posts the everyday documents");
        assertTrue(rp.get("FINANCE_VIEWER").contains("fi.auc.read") && rp.get("AUDITOR").contains("fi.lease.read") && rp.get("AUDITOR").contains("audit.security.read") && rp.get("AUDITOR").contains("ops.drill.read"));
        assertTrue(rp.get("CONTROLLER").containsAll(Set.of("co.co_overhead_run.create", "co.co_wip_run.create", "co.pricechange.read", "co.copa.read", "co.hierarchy.copy")) && !rp.get("CONTROLLER").contains("co.overheadrule.update"));
        assertTrue(rp.get("PROJECT_MANAGER").containsAll(Set.of("ps.pssettlement.create", "ps.billplan.credit", "ps.overhead.read")));
        assertTrue(rp.get("SALES_USER").containsAll(Set.of("sd.down_payment.create", "sd.packing.create", "sd.schedagr.release", "sd.variant.configure")));
        assertTrue(rp.get("PROCUREMENT_USER").containsAll(Set.of("mm.revaluation.create", "mm.outline.activate", "src.supplier_change.create", "src.supplier_change.submit", "src.award.optimise_exact")));
        assertTrue(rp.get("HR_USER").containsAll(Set.of("hcm.hrletter.issue", "hcm.nurturecamp.run", "hcm.compoff.expire", "hcm.w3jobs.run")));
        for (String p : List.of("ops.drill.create", "ops.drill.signoff", "ops.drill.update", "privacy.purpose.update", "privacy.notice.update", "privacy.consent.create", "privacy.privacyreq.create")) {
            assertTrue(rp.get("ADMIN").contains(p), p);
            for (String role : List.of("AUDITOR", "CONFIG_MANAGER", "HR_USER", "FINANCE_USER", "DPO")) assertFalse(rp.get(role).contains(p), role + " must not hold " + p);
        }
    }
}
