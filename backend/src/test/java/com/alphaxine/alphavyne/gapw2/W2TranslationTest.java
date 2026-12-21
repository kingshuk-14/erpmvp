package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.iam.internal.TranslationService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-083/084: translation tables are reference data; the region overrides the plain language; nothing ships. */
class W2TranslationTest {
    @Test void bundlesFallBackFromRegionToLanguageAndNeverInventText() {
        var stores = new InMemoryRecordStores();
        var st = stores.of("iam");
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        int[] n = {0};
        java.util.function.BiConsumer<String, Map<String, Object>> add = (kind, m) -> st.insert(new Doc(0, "ref." + kind, "T" + (++n[0]), null, "ACTIVE", null, null, null, 0, new LinkedHashMap<>(m), "t", at, "t", at, 0));
        add.accept("UI_TEXT", Map.of("key", "nav:/hcm/employee", "language", "hi", "text", "Karmachari"));
        add.accept("UI_TEXT", Map.of("key", "nav:/hcm/employee", "language", "hi-IN", "text", "Karmachari (India)"));
        add.accept("UI_TEXT", Map.of("key", "nav:/hcm/position", "language", "hi", "text", "Pad"));
        add.accept("MASTER_TEXT", Map.of("kind", "hcm.LEAVE_TYPE", "recordCode", "ANNUAL", "language", "hi", "text", "Varshik"));
        var svc = new TranslationService(stores);
        assertEquals(List.of("en", "hi", "hi-IN"), svc.languages());
        @SuppressWarnings("unchecked") Map<String, String> ui = (Map<String, String>) svc.bundle("hi-IN").get("ui");
        assertEquals("Karmachari (India)", ui.get("nav:/hcm/employee"), "the region overrides");
        assertEquals("Pad", ui.get("nav:/hcm/position"), "the plain language fills the rest");
        @SuppressWarnings("unchecked") Map<String, String> master = (Map<String, String>) svc.bundle("hi").get("master");
        assertEquals("Varshik", master.get("hcm.LEAVE_TYPE|ANNUAL"));
        assertTrue(((Map<?, ?>) svc.bundle("bn").get("ui")).isEmpty(), "no translation: empty, the screen keeps its own text");
        assertFalse(svc.bundle("hi").get("ui").toString().contains("India"));
        assertThrows(PlatformException.Invalid.class, () -> svc.bundle("../x"));
    }
}
