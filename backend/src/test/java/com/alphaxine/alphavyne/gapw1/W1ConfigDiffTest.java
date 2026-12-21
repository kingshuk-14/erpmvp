package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-082: comparing a signed bundle with this system's active configuration. */
class W1ConfigDiffTest {
    @Test void diffListsWhatDiffersAndChangesNothing() {
        TestEnv test = new TestEnv(), prod = new TestEnv();
        test.config.activate("ai.provider", "*", test.config.saveDraft("ai.provider", "*", "onprem", "", "a").version(), "a");
        test.config.activate("ai.enabled_tools", "*", test.config.saveDraft("ai.enabled_tools", "*", List.of("x"), "", "a").version(), "a");
        prod.config.activate("ai.provider", "*", prod.config.saveDraft("ai.provider", "*", "stub2", "", "a").version(), "a");
        Map<String, Object> bundle = test.config.exportBundle("a");
        Map<String, Object> d = prod.config.diffBundle(bundle);
        assertEquals(1, ((List<?>) d.get("different")).size());
        assertEquals(1, ((List<?>) d.get("onlyInBundle")).size());
        assertEquals(0, ((List<?>) d.get("onlyHere")).size());
        assertEquals("stub2", prod.config.string("ai.provider", "*"), "the diff changes nothing");
        assertEquals(0, prod.config.history("ai.enabled_tools", "*").size(), "no draft was stored");
    }

    @SuppressWarnings("unchecked")
    @Test void aTamperedBundleIsRefused() {
        TestEnv test = new TestEnv(), prod = new TestEnv();
        test.config.activate("ai.provider", "*", test.config.saveDraft("ai.provider", "*", "onprem", "", "a").version(), "a");
        Map<String, Object> bundle = test.config.exportBundle("a");
        List<Object> items = new ArrayList<>((List<Object>) bundle.get("items"));
        Map<String, Object> item = new LinkedHashMap<>((Map<String, Object>) items.get(0));
        item.put("value", "evil");
        items.set(0, item);
        Map<String, Object> forged = new LinkedHashMap<>(bundle);
        forged.put("items", items);
        assertThrows(PlatformException.Invalid.class, () -> prod.config.diffBundle(forged));
    }
}
