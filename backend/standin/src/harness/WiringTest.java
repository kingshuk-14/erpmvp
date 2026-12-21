package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import com.alphaxine.alphavyne.platform.org.internal.OrgStore;
import com.alphaxine.alphavyne.platform.org.internal.OrgUnitType;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

/** Builds the real bean graph by reflection (everything except Jdbc* repositories and Flyway) and runs the startup runners. */
class WiringTest {
    private static Path mainClasses() throws Exception {
        return Path.of(com.alphaxine.alphavyne.AlphaVyneApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    @Test void everyBeanWiresWithNoMissingAmbiguousOrCircularDependencies() throws Exception {
        MiniContext ctx = HarnessApp.build(mainClasses(), HarnessApp.props(false));
        assertTrue(ctx.all(Object.class).size() >= 50, "beans: " + ctx.all(Object.class).size());
        assertTrue(ctx.all(PermissionProvider.class).size() >= 13, "permission providers: " + ctx.all(PermissionProvider.class).size());
        assertEquals(17, ctx.all(ModuleDescriptor.class).size());   // fi, src, supplier portal, customer portal, mm, wm, sd, crm, plm, co, qm, pp + 5 planned module tiles (pm, ps, hcm, ewm, tm)
        assertTrue(ctx.all(Object.class).stream().filter(o -> o.getClass().isAnnotationPresent(RestController.class)).count() >= 14);
    }

    @Test void startupRunnersCreateThePermissionCatalogueAdminAndDemoData() throws Exception {
        MiniContext ctx = HarnessApp.build(mainClasses(), HarnessApp.props(true));
        IamStore iam = ctx.get(IamStore.class);
        assertEquals(15, iam.countUsers());                                // admin + fourteen demo users
        assertTrue(iam.permissions().size() >= 40);
        assertEquals(iam.permissions().size(), iam.rolePermissions().get("ADMIN").size());
        assertEquals(5, ctx.get(OrgStore.class).list(OrgUnitType.COMPANY_CODE).size() + ctx.get(OrgStore.class).list(OrgUnitType.PLANT).size()
                + ctx.get(OrgStore.class).list(OrgUnitType.STORAGE_LOCATION).size() + ctx.get(OrgStore.class).list(OrgUnitType.COST_CENTRE).size()
                + ctx.get(OrgStore.class).list(OrgUnitType.PROFIT_CENTRE).size());
        assertTrue(ctx.get(LedgerStore.class).entries("1000").size() > 0);       // finance demo journal posted
    }

    @Test void withoutDemoDataOnlyTheBootstrapAdminExists() throws Exception {
        MiniContext ctx = HarnessApp.build(mainClasses(), HarnessApp.props(false));
        assertEquals(1, ctx.get(IamStore.class).countUsers());
        assertEquals(0, ctx.get(OrgStore.class).list(OrgUnitType.COMPANY_CODE).size());
    }

    /** WP-12: the real bean graph (StartupGuard, JwtConfig, IamConfig) refuses to come up outside the dev profile when a secret is missing. */
    @Test void theBeanGraphRefusesToStartOutsideDevWithoutSecrets() throws Exception {
        java.util.Map<String, String> p = HarnessApp.props(false);
        p.remove("spring.profiles.active");
        p.remove("alphavyne.auth.jwt-secret");
        Exception e = org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> HarnessApp.build(mainClasses(), p));
        String all = String.valueOf(e) + (e.getCause() == null ? "" : e.getCause());
        assertTrue(all.contains("Refusing to start"), all);
    }

    @Test void theBeanGraphStartsOutsideDevWhenEverythingIsConfigured() throws Exception {
        java.util.Map<String, String> p = HarnessApp.props(false);
        p.put("spring.profiles.active", "json-logs");
        p.put("alphavyne.auth.mfa.encryption-key", "M2q8Ve4Tn7Xb1Kc9Dz3Fy6Lp0Rw5Hs8U");
        p.put("alphavyne.auth.jwt-secret", "J7f3kQ9xLm2Vb8Zt4Ry6Wc1Nd5Hp0GsA");
        p.put("alphavyne.migrations.mode", "skip");
        p.put("alphavyne.auth.mode", "local");
        p.put("harness.go-live-gate", "on");
        assertTrue(HarnessApp.build(mainClasses(), p).all(Object.class).size() >= 50);
    }

    /** A-812: outside dev the application refuses to start while the go-live gate is off. */
    @Test void theBeanGraphRefusesToStartOutsideDevWhenTheGoLiveGateIsOff() throws Exception {
        java.util.Map<String, String> p = HarnessApp.props(false);
        p.put("spring.profiles.active", "json-logs");
        p.put("alphavyne.auth.mfa.encryption-key", "M2q8Ve4Tn7Xb1Kc9Dz3Fy6Lp0Rw5Hs8U");
        p.put("alphavyne.auth.jwt-secret", "J7f3kQ9xLm2Vb8Zt4Ry6Wc1Nd5Hp0GsA");
        p.put("alphavyne.migrations.mode", "skip");
        p.put("alphavyne.auth.mode", "local");
        Exception e = org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> HarnessApp.build(mainClasses(), p));
        assertTrue((String.valueOf(e) + (e.getCause() == null ? "" : e.getCause())).contains("go_live_gate"));
    }
}
