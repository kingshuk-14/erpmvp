package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.notify.internal.OutputDetermination;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-055: the most specific output rule wins per channel. Demo codes only. */
public class W1OutputDeterminationTest {
    @Test void mostSpecificRuleWinsPerChannel() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var st = e.p.records().of("notify");
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        String[][] rules = {
                {"R1", "tst.INV", "", "", "PRINT", "GENERAL", "", "0"}, {"R2", "tst.INV", "1000", "", "PRINT", "COMPANY", "2", "0"}, {"R3", "tst.INV", "", "DE", "PRINT", "COUNTRY", "", "0"},
                {"R4", "tst.INV", "1000", "DE", "PRINT", "BOTH", "", "0"}, {"R5", "tst.INV", "", "", "EMAIL", "MAILA", "", "1"}, {"R6", "tst.INV", "", "", "EMAIL", "MAILB", "", "5"}, {"R7", "tst.OTHER", "", "", "PORTAL", "PORTALX", "", "0"}};
        for (String[] r : rules) {
            Map<String, Object> d = new LinkedHashMap<>(Map.of("name", r[0], "docType", r[1], "channel", r[4], "family", r[5], "priority", Long.parseLong(r[7])));
            if (!r[2].isEmpty()) d.put("company", r[2]);
            if (!r[3].isEmpty()) d.put("country", r[3]);
            if (!r[6].isEmpty()) d.put("copies", Long.parseLong(r[6]));
            st.insert(new Doc(0, "ref.OUTPUT_RULE", r[0], null, "ACTIVE", null, null, null, 0, d, "t", at, "t", at, 0));
        }
        var od = new OutputDetermination(e.p.records());
        var all = od.resolve("tst.INV", "1000", "de");
        assertEquals("BOTH", all.stream().filter(m -> "PRINT".equals(m.get("channel"))).findFirst().orElseThrow().get("family"));
        assertEquals("MAILB", all.stream().filter(m -> "EMAIL".equals(m.get("channel"))).findFirst().orElseThrow().get("family"), "equal specificity: higher priority");
        assertEquals("COMPANY", od.resolve("tst.INV", "1000", "IN").get(0).get("family"));
        assertEquals(2L, od.resolve("tst.INV", "1000", "IN").get(0).get("copies"));
        assertEquals("COUNTRY", od.resolve("tst.INV", "2000", "DE").get(0).get("family"));
        assertEquals("GENERAL", od.resolve("tst.INV", null, null).get(0).get("family"));
        assertTrue(od.resolve("tst.NONE", "1000", "DE").isEmpty());
    }
}
