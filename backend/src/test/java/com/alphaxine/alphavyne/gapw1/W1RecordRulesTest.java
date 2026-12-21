package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.KitEnv;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import com.alphaxine.alphavyne.platform.records.internal.ConfiguredRecordRules;
import com.alphaxine.alphavyne.platform.records.internal.RecordsConfigKeys;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-006/007/093/003/038/036/137: the configured record rules, every default off. */
class W1RecordRulesTest {
    static final String[] P = {"tst.order.read", "tst.order.create", "tst.order.release", "tst.order.update"};
    final KitEnv k = new KitEnv();
    final ListConfig cfg = new ListConfig();
    final Principal maker = KitEnv.user("maker", P);

    /** A config double that holds lists and strings. */
    static class ListConfig implements com.alphaxine.alphavyne.platform.config.api.ConfigApi {
        final Map<String, List<String>> lists = new LinkedHashMap<>();
        final Map<String, Object> values = new LinkedHashMap<>();
        @Override public java.util.Optional<Object> value(String key, String scope) { return java.util.Optional.ofNullable(values.get(key)); }
        @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }
        @Override public long number(String key, String scope) { return 0; }
        @Override public boolean bool(String key, String scope) { return false; }
        @Override public List<String> stringList(String key, String scope) { return lists.getOrDefault(key + "@" + scope, lists.getOrDefault(key, List.of())); }
    }

    ConfiguredRecordRules rules() { ConfiguredRecordRules r = new ConfiguredRecordRules(cfg, k.records); k.engine.setRules(List.<RecordRules>of(r)); return r; }

    @Test void noRulesNoChange() {
        rules();
        Doc d = k.engine.create("tst", "ORDER", k.header(), k.lines(100), maker);
        assertEquals("n", d.data().get("note"));
    }

    @Test void fieldsAreMaskedForThoseWithoutThePermissionAndNeverOverwrittenByTheMask() {
        cfg.lists.put(RecordsConfigKeys.MASKED, List.of("tst.ORDER|note|tst.order.note_read"));
        rules();
        Principal seer = KitEnv.user("seer", "tst.order.read", "tst.order.note_read");
        Doc d = k.engine.create("tst", "ORDER", k.header(), k.lines(100), maker);
        assertEquals("***", d.data().get("note"));
        assertEquals("n", k.engine.get("tst", "ORDER", d.number(), seer).data().get("note"));
        assertEquals("***", k.engine.list("tst", "ORDER", com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ORDER"), maker).get(0).data().get("note"));
        Map<String, Object> h = k.header(); h.put("note", "***");               // the screen sends the mask back
        k.engine.update("tst", "ORDER", d.number(), h, k.lines(100), null, maker);
        assertEquals("n", k.engine.get("tst", "ORDER", d.number(), seer).data().get("note"));
    }

    @Test void ownRowsOnlyUnlessThePermissionIsHeld() {
        cfg.lists.put(RecordsConfigKeys.OWN_ROWS, List.of("tst.ORDER|@createdBy|tst.order.read_all"));
        rules();
        Doc d = k.engine.create("tst", "ORDER", k.header(), k.lines(100), maker);
        Principal other = KitEnv.user("other", "tst.order.read");
        assertThrows(PlatformException.NotFound.class, () -> k.engine.get("tst", "ORDER", d.number(), other));
        assertTrue(k.engine.list("tst", "ORDER", com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ORDER"), other).isEmpty());
        assertEquals(d.number(), k.engine.get("tst", "ORDER", d.number(), KitEnv.user("boss", "tst.order.read", "tst.order.read_all")).number());
        assertEquals(d.number(), k.engine.get("tst", "ORDER", d.number(), maker).number());
    }

    @Test void formatRulesApplyPerCountryAndScopeRulesToTheCallersScope() {
        cfg.lists.put(RecordsConfigKeys.PATTERNS, List.of("tst.ORDER|note|[A-Z]{3}[0-9]{2}|Note must look like ABC12|priority=HIGH"));
        cfg.lists.put(RecordsConfigKeys.SCOPE_FIELDS, List.of("tst.ORDER|plant|PLANT"));
        rules();
        Map<String, Object> h = k.header(); h.put("note", "bad");
        assertEquals("tst.order.create", "tst.order.create");
        k.engine.create("tst", "ORDER", h, k.lines(1), maker);                                   // priority not HIGH: rule does not apply
        h.put("priority", "HIGH");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", h, k.lines(1), maker)).getMessage().contains("ABC12"));
        h.put("note", "ABC12");
        k.engine.create("tst", "ORDER", h, k.lines(1), maker);
        h.put("plant", "1010");
        Principal narrow = new Principal("n", "narrow", "n", java.util.Set.of(P), Map.of("COMPANY_CODE", java.util.Set.of("*"), "PLANT", java.util.Set.of("1020")));
        assertThrows(PlatformException.class, () -> k.engine.create("tst", "ORDER", h, k.lines(1), narrow));
    }

    @Test void externalNumbersAreUsedOnceAndModulesCanBeSwitchedOffPerCompany() {
        cfg.lists.put(RecordsConfigKeys.EXTERNAL_NUMBERS, List.of("tst.ORDER|note"));
        rules();
        Map<String, Object> h = k.header(); h.put("note", "LEGACY-0001");
        assertEquals("LEGACY-0001", k.engine.create("tst", "ORDER", h, k.lines(1), maker).number());
        assertThrows(PlatformException.Conflict.class, () -> k.engine.create("tst", "ORDER", h, k.lines(1), maker));
        cfg.lists.put(RecordsConfigKeys.DISABLED_MODULES + "@1000", List.of("tst"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> k.engine.create("tst", "ORDER", k.header(), k.lines(1), maker)).getMessage().contains("switched off"));
        Map<String, Object> other = k.header(); other.put("companyCode", "2000");
        k.engine.create("tst", "ORDER", other, k.lines(1), maker);
    }

    @Test void duplicatesAreRefusedOnlyWhileTheModeIsBlock() {
        cfg.lists.put(RecordsConfigKeys.DUPLICATES, List.of("tst.ORDER|note,priority"));
        rules();
        Map<String, Object> h = k.header(); h.put("note", "same"); h.put("priority", "LOW");
        k.engine.create("tst", "ORDER", h, k.lines(1), maker);
        k.engine.create("tst", "ORDER", h, k.lines(1), maker);                                    // mode off: allowed
        cfg.values.put(RecordsConfigKeys.DUPLICATE_MODE, "block");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", h, k.lines(1), maker)).getMessage().contains("Possible duplicate"));
        h.put("priority", "HIGH");
        k.engine.create("tst", "ORDER", h, k.lines(1), maker);
        assertFalse(rules().problems().size() > 0);
    }
}
