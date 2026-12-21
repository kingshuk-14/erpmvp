package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemorySettingsStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-083/085/086 (preferences), 100 (saved views) and 103 (dashboard layouts). */
class W1SettingsTest {
    final TestEnv env = new TestEnv();
    final SettingsService svc = new SettingsService(new InMemorySettingsStore(), env.clock);
    final Principal ann = TestEnv.principal("ann", Set.of(), Map.of());
    final Principal bob = TestEnv.principal("bob", Set.of(), Map.of());
    final Principal boss = TestEnv.principal("boss", Set.of("iam.setting.publish"), Map.of());

    @Test void preferencesDefaultThenOverrideAndAreValidated() {
        assertEquals("Asia/Kolkata", svc.preferences(ann).get("timeZone"));
        svc.save("PREFERENCES", null, Map.of("timeZone", "America/New_York", "dateFormat", "MDY", "numberGrouping", "WESTERN", "locale", "en-US"), false, ann);
        assertEquals("America/New_York", svc.preferences(ann).get("timeZone"));
        assertEquals("Asia/Kolkata", svc.preferences(bob).get("timeZone"), "personal");
        assertThrows(PlatformException.Invalid.class, () -> svc.save("PREFERENCES", null, Map.of("timeZone", "Mars/Base"), false, ann));
        for (String bad : new String[] {"//evil.example", "https://evil.example", "/../x", "hcm"}) assertThrows(PlatformException.Invalid.class, () -> svc.save("PREFERENCES", null, Map.of("landingPage", bad), false, ann));
        assertThrows(PlatformException.Invalid.class, () -> svc.save("PREFERENCES", null, Map.of("theme", "purple"), false, ann));
        svc.save("PREFERENCES", null, Map.of("theme", "dark", "density", "compact", "landingPage", "/hcm/leave"), false, ann);
        assertThrows(PlatformException.Invalid.class, () -> svc.save("PREFERENCES", null, Map.of("dateFormat", "XYZ", "bogus", 1), false, ann));
        assertThrows(PlatformException.Invalid.class, () -> svc.save("PREFERENCES", null, Map.of("locale", "en-US"), true, boss));
    }

    @Test void viewsArePrivateUntilPublishedByAPublisher() {
        svc.save("VIEW", "Open orders", Map.of("screen", "mm/PURCHASE_ORDER", "status", "OPEN"), false, ann);
        assertEquals(1, svc.list("VIEW", ann).size());
        assertTrue(svc.list("VIEW", bob).isEmpty());
        assertThrows(PlatformException.Forbidden.class, () -> svc.save("VIEW", "For all", Map.of("status", "OPEN"), true, ann));
        svc.save("LAYOUT", "Finance home", Map.of("widgets", java.util.List.of("cash", "ar")), true, boss);
        var seen = svc.list("LAYOUT", bob);
        assertEquals(1, seen.size());
        assertFalse(seen.get(0).mine());
        assertThrows(PlatformException.Forbidden.class, () -> svc.delete(seen.get(0).id(), bob));
        svc.delete(seen.get(0).id(), boss);
        assertTrue(svc.list("LAYOUT", bob).isEmpty());
    }

    @Test void savingTheSameNameReplacesAndBadKindsAreRefused() {
        svc.save("VIEW", "v", Map.of("q", "a"), false, ann);
        svc.save("VIEW", "v", Map.of("q", "b"), false, ann);
        assertEquals(1, svc.list("VIEW", ann).size());
        assertEquals("b", svc.list("VIEW", ann).get(0).data().get("q"));
        assertThrows(PlatformException.BadRequest.class, () -> svc.list("OTHER", ann));
        assertThrows(PlatformException.Invalid.class, () -> svc.save("VIEW", " ", Map.of(), false, ann));
    }
}
