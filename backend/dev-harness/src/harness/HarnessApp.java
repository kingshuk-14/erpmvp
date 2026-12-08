package harness;

import com.alphaxine.alphavyne.platform.testsupport.InMemoryStores;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Builds the real bean graph (every stereotype class except the Jdbc* repositories and Flyway) over in-memory stores. */
public final class HarnessApp {
    private HarnessApp() {}

    public static Map<String, String> props(boolean demo) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("spring.profiles.active", "dev");   // WP-12: the start-up safety checks are off only in the dev profile
        p.put("alphavyne.cors.allowed-origins", "http://localhost:5173");
        p.put("alphavyne.auth.jwt-secret", "harness-secret-harness-secret-harness-secret");
        p.put("alphavyne.auth.pbkdf2-iterations", "2000");
        p.put("alphavyne.auth.bootstrap-admin-password", "Harness-Bootstrap-Pw-1");
        p.put("alphavyne.demo-data", String.valueOf(demo));
        p.put("alphavyne.initial-fiscal-year", "2026");
        p.put("alphavyne.config.transport-key", "transport-key-transport-key-transport-key");
        return p;
    }

    public static MiniContext build(Path mainClasses, Map<String, String> props) throws Exception {
        MiniContext ctx = new MiniContext(props);
        boolean mfa = "on".equals(props.get("harness.mfa")) || "on".equals(System.getProperty("harness.mfa"));
        ctx.scan(mainClasses, c -> (mfa || !c.getSimpleName().equals("PolicyMfaGate")) && !c.getSimpleName().startsWith("Jdbc") && !c.getSimpleName().equals("DatabaseMigrations") && !c.getSimpleName().equals("DbRoleGuard")
                && !c.getSimpleName().equals("SecurityConfig"));
        if (!mfa) ctx.addInstance(new HarnessNoMfa());
        for (Object store : InMemoryStores.all()) ctx.addInstance(store);
        ctx.refresh();
        ctx.runRunners();
        return ctx;
    }
}
