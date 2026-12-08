package com.alphaxine.alphavyne.platform.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fails the build when any REST endpoint lacks an access declaration, uses an undeclared permission code, or when
 * the (short) lists of public / authenticated-only endpoints change without this test being edited on purpose.
 */
class PermissionLintTest {
    /** Only login and mode discovery may be called without a token. */
    static final Set<String> PUBLIC = Set.of("AuthController.mode", "AuthController.login", "AuthController.mfaEnrol", "AuthController.mfaConfirm", "AuthController.mfaVerify",
            "CareerSiteController.page", "CareerSiteController.apply");   // career site (HCM-009): published sites only, whitelisted fields, validated and rate limited in CareerPublicService   // mfa*: authorised by the short-lived challenge token in the body
    /** Any signed-in user, no specific permission. */
    static final Set<String> AUTHENTICATED_ONLY = Set.of("AuthController.me", "AuthController.mfaStatus", "AuthController.recoveryCodes", "AuthController.changePassword", "LauncherController.modules", "LauncherController.parkedModules", "RecordsController.meta", "RecordsController.lookup");
    /** Catalogue entries that gate the UI rather than a REST endpoint. */
    static final Set<String> UI_ONLY = uiOnly();

    private static Set<String> uiOnly() {
        Set<String> s = new TreeSet<>(Set.of("admin.console.access"));
        // Launcher tiles of modules that are not built yet carry a module access permission only (nothing to protect behind them).
        com.alphaxine.alphavyne.platform.shell.api.ModuleAccessPermissions.PLANNED.forEach(m -> s.add(m[0] + ".module.access"));
        return s;
    }

    record Endpoint(Class<?> controller, Method method) {
        String id() { return controller.getSimpleName() + "." + method.getName(); }
    }

    static boolean isMapping(Method m) {
        return m.isAnnotationPresent(GetMapping.class) || m.isAnnotationPresent(PostMapping.class) || m.isAnnotationPresent(PutMapping.class)
                || m.isAnnotationPresent(DeleteMapping.class) || m.isAnnotationPresent(RequestMapping.class);
    }

    static List<Endpoint> endpoints() throws Exception {
        List<Endpoint> out = new ArrayList<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!c.isAnnotationPresent(RestController.class)) continue;
            for (Method m : c.getDeclaredMethods()) if (isMapping(m)) out.add(new Endpoint(c, m));
        }
        return out;
    }

    static Set<String> catalogue() throws Exception {
        Set<String> codes = new TreeSet<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!PermissionProvider.class.isAssignableFrom(c) || c.isInterface() || Modifier.isAbstract(c.getModifiers()) || c.isAnonymousClass() || c.isSynthetic()) continue;
            for (PermissionDef d : ((PermissionProvider) c.getDeclaredConstructor().newInstance()).permissions()) {
                assertTrue(codes.add(d.code()), "permission declared twice: " + d.code());
            }
        }
        return codes;
    }

    @Test void thereAreEndpointsToCheck() throws Exception {
        assertTrue(endpoints().size() >= 50, "expected the platform + finance endpoints, found " + endpoints().size());
    }

    @Test void everyEndpointDeclaresExactlyOneAccessRule() throws Exception {
        List<String> bad = new ArrayList<>();
        for (Endpoint e : endpoints()) {
            int n = (e.method().isAnnotationPresent(RequirePermission.class) ? 1 : 0) + (e.method().isAnnotationPresent(RequireAuthenticated.class) ? 1 : 0)
                    + (e.method().isAnnotationPresent(PublicEndpoint.class) ? 1 : 0);
            if (n != 1) bad.add(e.id() + " declares " + n);
        }
        assertEquals(List.of(), bad);
    }

    @Test void everyPermissionUsedIsDeclaredInTheCatalogue() throws Exception {
        Set<String> cat = catalogue();
        List<String> bad = new ArrayList<>();
        for (Endpoint e : endpoints()) {
            RequirePermission p = e.method().getAnnotation(RequirePermission.class);
            if (p != null && !cat.contains(p.value())) bad.add(e.id() + " uses undeclared " + p.value());
        }
        assertEquals(List.of(), bad);
    }

    @Test void publicAndAuthenticatedOnlyEndpointListsArePinned() throws Exception {
        Set<String> pub = new TreeSet<>(), auth = new TreeSet<>();
        for (Endpoint e : endpoints()) {
            if (e.method().isAnnotationPresent(PublicEndpoint.class)) pub.add(e.id());
            if (e.method().isAnnotationPresent(RequireAuthenticated.class)) auth.add(e.id());
        }
        assertEquals(new TreeSet<>(PUBLIC), pub);
        assertEquals(new TreeSet<>(AUTHENTICATED_ONLY), auth);
    }

    @Test void everyCataloguePermissionIsEnforcedSomewhere() throws Exception {
        Set<String> used = new TreeSet<>();
        for (Endpoint e : endpoints()) {
            RequirePermission p = e.method().getAnnotation(RequirePermission.class);
            if (p != null) used.add(p.value());
        }
        // A permission nobody enforces is dead configuration (or a typo'd annotation elsewhere).
        Set<String> unused = new TreeSet<>(catalogue());
        unused.removeAll(used);
        unused.removeAll(UI_ONLY);
        unused.removeAll(ENFORCED_IN_SERVICE_CODE);
        unused.removeAll(CONFIGURED_APPROVAL_STEPS);
        unused.removeAll(engineEnforced());
        assertEquals(Set.of(), unused);
    }

    /** Row-level permissions that decide what a service returns to an authorised caller (HCM scope and restricted analytics); tested in HcmTalentScenarioTest and the HTTP HCM scenario. */
    static final Set<String> ENFORCED_IN_SERVICE_CODE = Set.of("hcm.scope.all", "hcm.diversity.read", "fi.closerun.override",
            // data-migration importers: MigrationService checks ImportHandler.permission() on every stage / validate / commit / rollback (see MigrationFrameworkTest)
            "fi.account.import", "fi.company.import", "fi.open_item.import", "fi.opening_balance.import", "org.unit.import", "migration.demo.manage", "mm.material_plant.import", "mm.stock_opening.import", "hcm.employee.import",
            "fi.tdscode.import");   // TdsCodeImporter (WP-02): MigrationService checks ImportHandler.permission()

    /** Approval-chain steps name these permissions in configuration; the workflow service enforces them when a request is decided. */
    static final Set<String> CONFIGURED_APPROVAL_STEPS = Set.of("workflow.approval.level1", "workflow.approval.level2", "workflow.approval.level3");

    /** Permissions of declared document types and reference kinds: enforced inside DocEngine / ReferenceService, not by an annotation. */
    static Set<String> engineEnforced() throws Exception {
        Set<String> out = new TreeSet<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.class.isAssignableFrom(c) || c.isInterface() || Modifier.isAbstract(c.getModifiers())) continue;
            com.alphaxine.alphavyne.platform.records.api.DocTypeProvider p = (com.alphaxine.alphavyne.platform.records.api.DocTypeProvider) c.getDeclaredConstructor().newInstance();
            for (var t : p.docTypes()) {
                out.add(t.readPermission()); out.add(t.createPermission()); out.add(t.updatePermission());
                t.transitions().forEach(x -> out.add(x.permission()));
            }
            for (var k : p.refKinds()) { out.add(k.readPermission()); out.add(k.updatePermission()); }
        }
        return out;
    }

    @Test void documentTypeDefinitionsAreConsistentAndTheirPermissionsDeclared() throws Exception {
        Set<String> cat = catalogue();
        List<String> bad = new ArrayList<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.class.isAssignableFrom(c) || c.isInterface() || Modifier.isAbstract(c.getModifiers())) continue;
            com.alphaxine.alphavyne.platform.records.api.DocTypeProvider p = (com.alphaxine.alphavyne.platform.records.api.DocTypeProvider) c.getDeclaredConstructor().newInstance();
            for (var t : p.docTypes()) {
                if (!t.statuses().contains(t.initialStatus())) bad.add(t.key() + ": initial status not in statuses");
                if (!t.statuses().containsAll(t.editableStatuses())) bad.add(t.key() + ": editable status not in statuses");
                for (var x : t.transitions()) {
                    if (!t.statuses().contains(x.to())) bad.add(t.key() + "." + x.action() + ": unknown target " + x.to());
                    if (!t.statuses().containsAll(x.from())) bad.add(t.key() + "." + x.action() + ": unknown source status");
                    if (!cat.contains(x.permission())) bad.add(t.key() + "." + x.action() + ": undeclared permission " + x.permission());
                }
                for (var d : t.permissions()) if (!cat.contains(d.code())) bad.add(t.key() + ": undeclared " + d.code());
            }
            for (var k : p.refKinds()) if (!cat.contains(k.readPermission()) || !cat.contains(k.updatePermission())) bad.add(k.module() + "." + k.kind() + ": config permissions undeclared");
        }
        assertEquals(List.of(), bad);
    }

    @Test void endpointsLiveUnderApiAndNeverUseWildcardPaths() throws Exception {
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (!c.isAnnotationPresent(RestController.class)) continue;
            RequestMapping rm = c.getAnnotation(RequestMapping.class);
            assertTrue(rm != null && rm.value().length == 1 && rm.value()[0].startsWith("/api/"), c.getSimpleName() + " must be mapped under /api/");
            assertTrue(!rm.value()[0].contains("*"), c.getSimpleName());
        }
    }

    @Test void theLintRecognisesAnUnprotectedEndpoint() throws Exception {
        class Leaky { @GetMapping("/x") public void leak() {} }
        Method m = Leaky.class.getMethod("leak");
        assertTrue(isMapping(m) && !m.isAnnotationPresent(RequirePermission.class));
    }
}
