package com.alphaxine.alphavyne.platform.config.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigServiceTest {
    private final TestEnv env = new TestEnv();
    private final ConfigService cfg = env.config;

    @Test void declaredDefaultsApplyUntilSomethingIsActivated() {
        assertEquals("stub", cfg.string("ai.provider", "*"));
        assertEquals(20L, cfg.number("ai.rate_limit_per_minute", "*"));
        assertEquals(List.of("*"), cfg.stringList("ai.enabled_tools", "*"));
        assertThrows(IllegalArgumentException.class, () -> cfg.value("not.declared", "*"));
    }

    @Test void draftIsInvisibleUntilActivatedThenReplacesTheOldValue() {
        ConfigItem d = cfg.saveDraft("ai.provider", "*", "onprem", "switch", "alice");
        assertEquals(1, d.version());
        assertEquals("stub", cfg.string("ai.provider", "*"));               // draft is not live
        ConfigItem a = cfg.activate("ai.provider", "*", 1, "alice");
        assertEquals("onprem", cfg.string("ai.provider", "*"));
        assertEquals("alice", a.activatedBy());
        cfg.saveDraft("ai.provider", "*", "stub", "back", "alice");
        cfg.activate("ai.provider", "*", 2, "bob");
        List<ConfigItem> h = cfg.history("ai.provider", "*");
        assertEquals(List.of("ACTIVE", "SUPERSEDED"), h.stream().map(ConfigItem::status).toList());
        assertEquals("onprem", h.get(1).value());                            // history keeps the old value and who/when
        assertEquals(2, env.audit.count("ACTIVATED"));
    }

    @Test void savingAnotherDraftDiscardsTheFirstAndVersionsKeepCounting() {
        cfg.saveDraft("ai.rate_limit_per_minute", "*", 5L, "", "a");
        ConfigItem second = cfg.saveDraft("ai.rate_limit_per_minute", "*", 7L, "", "a");
        assertEquals(2, second.version());
        assertEquals(List.of("DRAFT", "DISCARDED"), cfg.history("ai.rate_limit_per_minute", "*").stream().map(ConfigItem::status).toList());
        assertThrows(PlatformException.Conflict.class, () -> cfg.activate("ai.rate_limit_per_minute", "*", 1, "a"));   // stale review
        cfg.activate("ai.rate_limit_per_minute", "*", 2, "a");
        assertEquals(7L, cfg.number("ai.rate_limit_per_minute", "*"));
    }

    @Test void discardRemovesTheDraftOnly() {
        cfg.saveDraft("ai.provider", "*", "x", "", "a");
        cfg.discardDraft("ai.provider", "*", "a");
        assertThrows(PlatformException.NotFound.class, () -> cfg.activate("ai.provider", "*", 1, "a"));
        assertThrows(PlatformException.NotFound.class, () -> cfg.discardDraft("ai.provider", "*", "a"));
        assertEquals("stub", cfg.string("ai.provider", "*"));
    }

    @Test void scopedValueOverridesGlobalAndFallsBack() {
        cfg.saveDraft("ai.rate_limit_per_minute", "1000", 3L, "", "a");
        cfg.activate("ai.rate_limit_per_minute", "1000", 1, "a");
        assertEquals(3L, cfg.number("ai.rate_limit_per_minute", "1000"));
        assertEquals(20L, cfg.number("ai.rate_limit_per_minute", "2000"));
        assertEquals(20L, cfg.number("ai.rate_limit_per_minute", "*"));
    }

    @Test void valuesAreTypeCheckedAndKeysMustBeDeclared() {
        assertThrows(PlatformException.Invalid.class, () -> cfg.saveDraft("ai.rate_limit_per_minute", "*", "ten", "", "a"));
        assertThrows(PlatformException.Invalid.class, () -> cfg.saveDraft("ai.provider", "*", 5L, "", "a"));
        assertThrows(PlatformException.Invalid.class, () -> cfg.saveDraft("ai.provider", "*", "  ", "", "a"));
        assertThrows(PlatformException.Invalid.class, () -> cfg.saveDraft("ai.enabled_tools", "*", List.of(1L), "", "a"));
        assertThrows(PlatformException.NotFound.class, () -> cfg.saveDraft("made.up", "*", "x", "", "a"));
        assertThrows(PlatformException.Invalid.class, () -> cfg.saveDraft("ai.provider", "bad scope", "x", "", "a"));
    }

    @Test void fourEyesRuleBlocksSelfActivation() {
        TestEnv strict = new TestEnv(false, true);
        strict.config.saveDraft("ai.provider", "*", "x", "", "alice");
        assertThrows(PlatformException.Forbidden.class, () -> strict.config.activate("ai.provider", "*", 1, "alice"));
        strict.config.activate("ai.provider", "*", 1, "bob");
        assertEquals("x", strict.config.string("ai.provider", "*"));
    }

    @Test void transportBundleRoundTripsBetweenEnvironments() {
        cfg.saveDraft("ai.provider", "*", "onprem", "", "a"); cfg.activate("ai.provider", "*", 1, "a");
        cfg.saveDraft("ai.enabled_tools", "*", List.of("fi.get_trial_balance"), "", "a"); cfg.activate("ai.enabled_tools", "*", 1, "a");
        Map<String, Object> bundle = cfg.exportBundle("a");

        TestEnv prod = new TestEnv();
        assertEquals(2, prod.config.importBundle(bundle, "releaser"));
        assertEquals("stub", prod.config.string("ai.provider", "*"));        // imported as DRAFT only
        prod.config.activate("ai.provider", "*", 1, "approver");
        prod.config.activate("ai.enabled_tools", "*", 1, "approver");
        assertEquals("onprem", prod.config.string("ai.provider", "*"));
        assertEquals(List.of("fi.get_trial_balance"), prod.config.stringList("ai.enabled_tools", "*"));
        assertEquals(0, prod.config.importBundle(bundle, "releaser"));        // already identical: nothing to do
    }

    @Test void tamperedOrForeignBundlesAreRejected() {
        cfg.saveDraft("ai.provider", "*", "onprem", "", "a"); cfg.activate("ai.provider", "*", 1, "a");
        Map<String, Object> bundle = cfg.exportBundle("a");
        @SuppressWarnings("unchecked") List<Object> items = new ArrayList<>((List<Object>) bundle.get("items"));
        @SuppressWarnings("unchecked") Map<String, Object> item = new LinkedHashMap<>((Map<String, Object>) items.get(0));
        item.put("value", "evil");
        items.set(0, item);
        Map<String, Object> forged = new LinkedHashMap<>(bundle);
        forged.put("items", items);
        TestEnv prod = new TestEnv();
        assertThrows(PlatformException.Invalid.class, () -> prod.config.importBundle(forged, "x"));
        assertEquals(1, prod.audit.count("BUNDLE_REJECTED"));
        assertThrows(PlatformException.Invalid.class, () -> prod.config.importBundle(Map.of("format", "other"), "x"));
        assertThrows(PlatformException.Invalid.class, () -> prod.config.importBundle(null, "x"));
        // key order inside values does not matter for the signature
        assertEquals(ConfigService.canonical(Map.of("b", 1L, "a", 2L)), ConfigService.canonical(new LinkedHashMap<>(Map.of("a", 2L, "b", 1L))));
    }

    @Test void transportNeedsAKey() {
        TestEnv keyless = new TestEnv((org.springframework.security.oauth2.jwt.JwtDecoder) token -> null, true);
        assertThrows(PlatformException.Conflict.class, () -> keyless.config.exportBundle("a"));
        assertFalse(cfg.exportBundle("a").isEmpty());
        assertTrue(cfg.exportBundle("a").containsKey("signature"));
    }
}
