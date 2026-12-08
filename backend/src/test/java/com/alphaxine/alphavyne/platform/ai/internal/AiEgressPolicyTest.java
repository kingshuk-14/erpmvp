package com.alphaxine.alphavyne.platform.ai.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.ai.api.AiPermissions;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAiStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WP-12 item 4, the enforcement test: under the DEFAULT policy PERSONAL_DATA and FINANCIAL_DATA cannot be enabled or sent, an override exists only as an explicit
 * deployment setting that logs, BUSINESS_DATA goes to one provider only, plain http is for loopback / private endpoints only.
 */
class AiEgressPolicyTest {
    private final TestEnv env = new TestEnv();
    private final InMemoryAiStore store = new InMemoryAiStore();

    private AiAdminService admin(AiEgressPolicy p) { return new AiAdminService(store, env.audit, new SecretResolver(), p); }

    private static AiAdminService.ProviderInput in(String endpoint, List<String> classes) {
        return new AiAdminService.ProviderInput("OPENAI_COMPATIBLE", endpoint, "m", "", classes, null, null, null, null, null, null, null);
    }

    @Test void defaultPolicyAllowsBusinessDataOnly() {
        AiEgressPolicy p = AiEgressPolicy.defaults();
        assertEquals(Set.of("BUSINESS_DATA"), p.allowedClasses());
        assertEquals(Set.of("PERSONAL_DATA", "FINANCIAL_DATA"), p.blocked(Set.of("BUSINESS_DATA", "PERSONAL_DATA", "FINANCIAL_DATA")));
        assertFalse(p.overrideActive());
    }

    @Test void personalAndFinancialDataCannotBeConfiguredOrEnabledWithoutTheOverride() {
        AiAdminService a = admin(AiEgressPolicy.defaults());
        for (String blocked : List.of("PERSONAL_DATA", "FINANCIAL_DATA")) {
            PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> a.saveProvider("cloud", in("https://p.example/v1", List.of("BUSINESS_DATA", blocked)), "admin"));
            assertTrue(e.getMessage().contains("blocked") || e.errors().toString().contains("blocked"), String.valueOf(e.errors()));
        }
        assertTrue(a.saveProvider("cloud", in("https://p.example/v1", List.of("BUSINESS_DATA")), "admin").dataClasses().equals(List.of("BUSINESS_DATA")));
        assertTrue(a.setEnabled("cloud", true, "admin").enabled());
    }

    @Test void aProviderRowThatAlreadyHoldsABlockedClassCannotBeEnabledAndNeverReceivesTheData() {
        store.saveProvider(new AiStore.Provider("legacy", "OPENAI_COMPATIBLE", false, "https://p.example/v1", "m", "", Set.of("BUSINESS_DATA", "PERSONAL_DATA"), null, null, null, 30, 2, 30, 200000));
        AiAdminService a = admin(AiEgressPolicy.defaults());
        assertThrows(PlatformException.Invalid.class, () -> a.setEnabled("legacy", true, "admin"));
        // even if the row is switched on directly in the database the call is refused before anything is sent
        store.saveProvider(new AiStore.Provider("legacy", "OPENAI_COMPATIBLE", true, "https://p.example/v1", "m", "", Set.of("BUSINESS_DATA", "PERSONAL_DATA"), null, null, null, 30, 2, 30, 200000));
        AiEgress egress = new AiEgress(a, store, env.audit, env.clock);
        AiProvider.Request req = new AiProvider.Request("sys", List.of(new AiProvider.Message("TOOL", "{\"name\":\"x\"}", "hcm.get_employee")), List.of());
        Principal who = TestEnv.principal("acc", Set.of(AiPermissions.COPILOT_USE), Map.of());
        boolean[] called = {false};
        AiProvider spy = new AiProvider() {
            @Override public String id() { return "legacy"; }
            @Override public Step next(Request r) { called[0] = true; return null; }
        };
        PlatformException e = assertThrows(PlatformException.Forbidden.class, () -> egress.call(new AiRouter.Resolved("legacy", spy, store.provider("legacy").orElseThrow()), "copilot", who, req));
        assertTrue(e.getMessage().contains("PERSONAL_DATA") && e.getMessage().contains("Nothing was sent"));
        assertFalse(called[0], "the provider must not be called");
        assertEquals(1, env.audit.count("EXTERNAL_CALL_DENIED"));
    }

    @Test void theOverrideIsExplicitLoggedAndAudited() {
        AiEgressPolicy p = new AiEgressPolicy("PERSONAL_DATA", "localhost");
        assertTrue(p.overrideActive());
        assertEquals(Set.of("BUSINESS_DATA", "PERSONAL_DATA"), p.allowedClasses());
        assertEquals(Set.of("FINANCIAL_DATA"), p.blocked(Set.of("BUSINESS_DATA", "PERSONAL_DATA", "FINANCIAL_DATA")), "an override of one class does not open the other");
        assertEquals(Set.of("PERSONAL_DATA"), p.reliesOnOverride(Set.of("BUSINESS_DATA", "PERSONAL_DATA")));
        AiAdminService a = admin(p);
        a.saveProvider("cloud", in("https://p.example/v1", List.of("BUSINESS_DATA", "PERSONAL_DATA")), "admin");
        assertEquals(1, env.audit.count("PROVIDER_CREATED"));
        assertTrue(env.audit.last().detail().contains("POLICY OVERRIDE: PERSONAL_DATA"), env.audit.last().detail());
        assertThrows(IllegalStateException.class, () -> new AiEgressPolicy("BUSINESS_DATA", ""), "BUSINESS_DATA is not an override");
        assertThrows(IllegalStateException.class, () -> new AiEgressPolicy("NOPE_DATA", ""));
    }

    @Test void businessDataGoesToOneExternalProviderOnly() {
        AiAdminService a = admin(AiEgressPolicy.defaults());
        a.saveProvider("one", in("https://one.example/v1", List.of("BUSINESS_DATA")), "admin");
        a.saveProvider("two", in("https://two.example/v1", List.of("BUSINESS_DATA")), "admin");
        a.setEnabled("one", true, "admin");
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> a.setEnabled("two", true, "admin"));
        assertTrue(e.getMessage().contains("Only one external AI provider"), e.getMessage());
        a.setEnabled("one", false, "admin");
        assertTrue(a.setEnabled("two", true, "admin").enabled());
    }

    @Test void plainHttpOnlyForLoopbackOrPrivateEndpoints() {
        AiEgressPolicy p = AiEgressPolicy.defaults();
        for (String ok : List.of("https://api.example.com", "http://localhost:8000/v1", "http://127.0.0.1:11434", "http://127.9.9.9", "http://10.1.2.3/v1", "http://172.16.0.5", "http://172.31.255.1", "http://192.168.1.20:8080", "http://[::1]:8000"))
            assertNull(p.endpointProblem(ok), ok);
        for (String bad : List.of("http://api.example.com", "http://8.8.8.8", "http://172.32.0.1", "http://172.15.0.1", "http://192.169.1.1", "http://11.0.0.1", "http://10.0.0.1.example.com", "ftp://x", "http://999.1.1.1", "http://intranet-llm"))
            assertNotNull(p.endpointProblem(bad), bad);
        assertNull(new AiEgressPolicy("", "intranet-llm,models.corp.internal").endpointProblem("http://intranet-llm:8000"), "a listed private host name is accepted");
        assertNotNull(new AiEgressPolicy("", "intranet-llm").endpointProblem("http://other-llm:8000"));
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> admin(p).saveProvider("xx", in("http://api.example.com/v1", List.of("BUSINESS_DATA")), "admin"));
        assertTrue(String.valueOf(e.errors()).contains("loopback or private-network"), String.valueOf(e.errors()));
    }

    @Test void theAdminConsoleShowsThePolicyAndTheRedactionLabel() {
        AiAdminService.EgressPolicyView v = admin(AiEgressPolicy.defaults()).view().egressPolicy();
        assertEquals(List.of("BUSINESS_DATA"), v.allowedDataClasses());
        assertEquals(List.of("FINANCIAL_DATA", "PERSONAL_DATA"), v.blockedDataClasses().stream().sorted().toList());
        assertFalse(v.overrideActive());
        assertTrue(v.redactionLabel().startsWith("Best effort, not a control"));
    }
}
