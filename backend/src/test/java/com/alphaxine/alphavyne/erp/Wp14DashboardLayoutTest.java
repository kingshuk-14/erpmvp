package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.co.api.DashboardTemplates;
import com.alphaxine.alphavyne.co.internal.service.DashboardLayoutService;
import com.alphaxine.alphavyne.co.internal.web.CoDashboardController;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.iam.internal.PermissionSync;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryIamStore;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-14: four fixed role views with built-in defaults and three templates; a layout is published only with co.dashboard.publish; users cannot edit layouts. */
class Wp14DashboardLayoutTest {
    final ErpEnv e = ErpEnv.inMemory();
    final RecordingAudit audit = new RecordingAudit();
    final DashboardLayoutService svc = new DashboardLayoutService(e.p.records(), audit, e.p.clock());
    final Principal publisher = new Principal("u1", "pub", "Pub", Set.of(CoPermissions.DASH_PUBLISH), Map.of());
    final Principal viewer = new Principal("u2", "pm", "PM", Set.of("ps.module.access", "co.dashboard.read"), Map.of());

    @SuppressWarnings("unchecked") static List<Map<String, Object>> list(Map<String, Object> m, String k) { return (List<Map<String, Object>>) m.get(k); }

    @Test void fourFixedRolesAndThreeTemplatesAreServedWithBuiltInDefaults() {
        Map<String, Object> l = svc.layouts();
        assertEquals(List.of("PMO", "DELIVERY_HEAD", "PM", "FINANCE"), list(l, "roles").stream().map(r -> (String) r.get("role")).toList());
        assertTrue(list(l, "roles").stream().allMatch(r -> "DEFAULT".equals(r.get("source"))));
        assertEquals(3, list(l, "templates").size());
        assertEquals(false, l.get("editable"));
        assertTrue(DashboardTemplates.ROLES.stream().allMatch(r -> r.defaultWidgets().size() >= 4));
    }

    @Test void onlyAHolderOfThePublishPermissionCanPublishOrWithdraw() {
        assertThrows(PlatformException.Forbidden.class, () -> svc.publish("PMO", "DELIVERY_OVERVIEW", null, viewer));
        assertThrows(PlatformException.Forbidden.class, () -> svc.publish("PMO", "DELIVERY_OVERVIEW", null, null));
        assertThrows(PlatformException.Forbidden.class, () -> svc.withdraw("PMO", viewer));
        assertEquals(0, audit.count("DASHBOARD_LAYOUT_PUBLISHED"));
        Map<String, Object> after = svc.publish("PMO", "DELIVERY_OVERVIEW", null, publisher);
        Map<String, Object> pmo = list(after, "roles").get(0);
        assertEquals("PUBLISHED", pmo.get("source"));
        assertEquals("DELIVERY_OVERVIEW", pmo.get("template"));
        assertEquals("pub", pmo.get("publishedBy"));
        assertEquals(DashboardTemplates.template("DELIVERY_OVERVIEW").widgets(), pmo.get("widgets"));
        assertEquals("DEFAULT", list(after, "roles").get(1).get("source"), "the other roles are untouched");
        assertEquals(1, audit.count("DASHBOARD_LAYOUT_PUBLISHED"));
        // republish replaces; withdraw goes back to the default
        svc.publish("PMO", null, List.of("kpiProjects", "projectHealth"), publisher);
        assertEquals(List.of("kpiProjects", "projectHealth"), list(svc.layouts(), "roles").get(0).get("widgets"));
        assertEquals("DEFAULT", list(svc.withdraw("PMO", publisher), "roles").get(0).get("source"));
        assertEquals(1, audit.count("DASHBOARD_LAYOUT_WITHDRAWN"));
    }

    @Test void layoutsAreValidated() {
        assertThrows(PlatformException.Invalid.class, () -> svc.publish("CEO", "DELIVERY_OVERVIEW", null, publisher), "the views are fixed");
        assertThrows(PlatformException.Invalid.class, () -> svc.publish("PMO", "NO_SUCH", null, publisher));
        assertThrows(PlatformException.Invalid.class, () -> svc.publish("PMO", null, List.of(), publisher));
        assertThrows(PlatformException.Invalid.class, () -> svc.publish("PMO", null, List.of("ok1", "<script>"), publisher));
        assertThrows(PlatformException.Invalid.class, () -> svc.publish("PMO", null, List.of("kpiA", "kpiA"), publisher));
    }

    @Test void thereIsNoEditEndpointAndNoRoleExceptAdminAndPmoAdminHoldsPublish() {
        for (Method m : CoDashboardController.class.getDeclaredMethods()) assertTrue(List.of("layouts", "publish", "withdraw").contains(m.getName()), m.getName());
        InMemoryIamStore store = new InMemoryIamStore();
        new PermissionSync(store, List.of(new IamPermissions(), new CoPermissions(), new com.alphaxine.alphavyne.ps.api.PsPermissions())).sync();
        assertTrue(store.rolePermissions().get("ADMIN").contains("co.dashboard.publish"));
        for (var en : store.rolePermissions().entrySet()) {
            if (en.getKey().equals("ADMIN")) continue;
            if (en.getKey().equals("PMO_ADMIN")) { assertTrue(en.getValue().contains("co.dashboard.publish"), "A-825: PMO_ADMIN holds publish"); continue; }
            assertFalse(en.getValue().contains("co.dashboard.publish"), en.getKey() + " must not hold the publish permission");
            assertFalse(en.getValue().contains("co.dashlayout.update"), en.getKey() + " must not hold the layout update permission");
        }
        assertTrue(store.rolePermissions().get("CONTROLLER").contains("co.dashboard.read"), "the controller keeps the other co permissions");
        assertTrue(store.rolePermissions().get("PROJECT_MANAGER").contains("ps.reconciliation.read"));
    }
}
