package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberRange;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingConfigKeys;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingIndicator;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PLATFORM-039: the exhaustion indicator. */
class W1NumberingIndicatorTest {
    final ConfigApi cfg = new ConfigApi() {
        @Override public Optional<Object> value(String key, String scope) { return Optional.empty(); }
        @Override public String string(String key, String scope) { return ""; }
        @Override public long number(String key, String scope) { return key.equals(NumberingConfigKeys.WARN) ? 80 : 95; }
        @Override public boolean bool(String key, String scope) { return false; }
        @Override public List<String> stringList(String key, String scope) { return List.of(); }
    };

    @Test void warnsAndTurnsCriticalAsARangeFillsUp() {
        InMemoryNumberRangeStore store = new InMemoryNumberRangeStore();
        NumberRange r = store.insert(new NumberRange(0, "T_DOC", "*", 0, "T-", 4, 1, 100, true, "t", 0));
        NumberingIndicator ind = new NumberingIndicator(store, cfg);
        assertEquals(Severity.OK, ind.indicators().get(0).severity());
        store.update(new NumberRange(r.id(), "T_DOC", "*", 0, "T-", 4, 85, 100, true, "t", r.version()));
        assertEquals(Severity.WARNING, ind.indicators().get(0).severity());
        assertEquals(1, ind.indicators().get(0).value());
        NumberRange r2 = store.find(r.id()).orElseThrow();
        store.update(new NumberRange(r.id(), "T_DOC", "*", 0, "T-", 4, 97, 100, true, "t", r2.version()));
        assertEquals(Severity.CRITICAL, ind.indicators().get(0).severity());
        NumberRange r3 = store.find(r.id()).orElseThrow();
        store.update(new NumberRange(r.id(), "T_DOC", "*", 0, "T-", 4, 97, 100, false, "t", r3.version()));
        assertEquals(Severity.OK, ind.indicators().get(0).severity(), "an inactive range is not watched");
    }
}
