package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPriceChange;
import com.alphaxine.alphavyne.co.api.InventoryRevaluation;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-073: the revaluation of existing stock after a standard price change is calculated always and posted only through a registered port (fails closed otherwise). */
class CoPriceChangeW3Test {
    static CoPsW3Env env() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.stockQtyMilli = 5_000L; e.stockUnitPrice = 100L;
        Map<String, Object> d = m("material", "FG-1", "plant", "P1", "companyCode", "1000", "costingDate", "2026-11-01", "currency", "INR", "materialUnit", 90L, "activityUnit", 60L, "totalUnit", 150L);
        e.p.records().of("co").insert(new Doc(0, CoDocTypes.ESTIMATE, "EST-1", "1000", "RELEASED", null, LocalDate.parse("2026-11-01"), "INR", 150L, d, "t", Instant.now(), "t", Instant.now(), 0));
        return e;
    }

    @Test void thePreviewAlwaysWorksButPostingFailsClosedUntilAnAdapterRegisters() {
        CoPsW3Env e = env();
        Map<String, Object> pv = e.priceService.preview("1000", "P1", LocalDate.parse("2026-11-30"));
        assertEquals(250L, Data.lng(pv, "total"), "5 units x (150 - 100)");
        assertEquals(false, pv.get("portAvailable"));
        Doc d = e.create("co", CoPriceChange.DOC, m("companyCode", "1000", "plant", "P1", "postingDate", "2026-11-30", "currency", "INR"), null);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoPriceChange.DOC, d.number(), "post", Map.of(), e.user)).getMessage().contains(CoPriceChange.CFG_ENABLED));
        e.p.config().values.put(CoPriceChange.CFG_ENABLED, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoPriceChange.DOC, d.number(), "post", Map.of(), e.user)).getMessage().contains("not available yet"));
        List<String> calls = new ArrayList<>();
        e.revaluers.add(new InventoryRevaluation() {
            public boolean available() { return true; }
            public Result revalue(Request r) { calls.add("R " + r.material() + " " + r.amount()); return new Result("MR-1"); }
            public void reverse(String c, String m, String t, String id, LocalDate dt, String reason, String by) { calls.add("V " + id); }
        });
        Doc ok = e.engine.transition("co", CoPriceChange.DOC, d.number(), "post", Map.of(), e.user);
        assertEquals("POSTED", ok.status());
        assertEquals(List.of("R FG-1 250"), calls);
        e.engine.transition("co", CoPriceChange.DOC, d.number(), "reverse", m("reason", "Wrong estimate"), e.user);
        assertEquals(2, calls.size());
        e.stockUnitPrice = 150L;
        assertEquals(0L, Data.lng(e.priceService.preview("1000", "P1", LocalDate.parse("2026-11-30")), "total"), "stock already at the standard");
    }
}
