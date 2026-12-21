package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.AgingService;
import com.alphaxine.alphavyne.fi.internal.service.CollectionsService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 collections (FI-087): disputes, promises to pay, activities and the collector worklist, over a real receivable. */
class B1CollectionsTest {
    @Test @SuppressWarnings("unchecked") void theWorklistRanksOverdueCustomersAndShowsDisputesPromisesAndContacts() {
        B1Env e = B1Env.inMemory();
        String c1 = e.fiEnv.partner("CUSTOMER"), c2 = e.fiEnv.partner("CUSTOMER");
        for (var x : List.of(Map.entry(c1, 100_000L), Map.entry(c2, 40_000L)))
            e.fiEnv.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-08-01"), "INR", "sd", "SD_BILLING", "B-" + x.getKey(), x.getKey(), null, null, Map.of(),
                    List.of(new PostingRequest.Item("GROSS", x.getValue()), new PostingRequest.Item("NET", x.getValue())), List.of(), "sd"));
        e.p.config().values.put("fi.ar.payment_terms_days", 30L);
        CollectionsService svc = new CollectionsService(new AgingService(e.fiEnv.subledger, e.p.config()), e.p.records(), e.p.config());
        LocalDate asOf = LocalDate.parse("2026-11-19");
        assertEquals(false, svc.worklist("1000", asOf, null).get("enabled"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiB1.DISPUTE, m("companyCode", "1000", "openedOn", "2026-11-01", "customer", c1, "amount", 10_000L, "reason", "PRICE"), null)).getMessage().contains("not switched on"));
        e.p.config().values.put(FiB1.CFG_COLLECTIONS, true);
        var rows = (List<Map<String, Object>>) svc.worklist("1000", asOf, null).get("rows");
        assertEquals(List.of(c1, c2), rows.stream().map(r -> r.get("customer")).toList(), "the larger overdue amount first");
        assertEquals(100_000L, rows.get(0).get("overdue"));

        var dsp = e.create("fi", FiB1.DISPUTE, m("companyCode", "1000", "openedOn", "2026-11-01", "customer", c1, "amount", 30_000L, "reason", "QUANTITY", "description", "short delivery"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiB1.DISPUTE, m("companyCode", "1000", "openedOn", "2026-11-01", "customer", c1, "amount", 0L, "reason", "PRICE"), null));
        assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiB1.DISPUTE, m("companyCode", "1000", "openedOn", "2026-11-01", "customer", c1, "amount", 5L, "reason", "PRICE", "entryNumber", "JV/NOPE"), null));
        e.create("fi", FiB1.PROMISE, m("companyCode", "1000", "customer", c2, "amount", 40_000L, "promisedOn", "2026-11-10"), null);   // lapsed
        e.create("fi", FiB1.COLLACT, m("companyCode", "1000", "customer", c1, "doneOn", "2026-11-15", "channel", "CALL", "note", "will check the delivery note", "nextActionOn", "2026-11-18"), null);
        var w = svc.worklist("1000", asOf, null);
        rows = (List<Map<String, Object>>) w.get("rows");
        assertEquals(List.of(c2, c1), rows.stream().map(r -> r.get("customer")).toList(), "a lapsed promise goes first");
        assertEquals("YES", rows.get(0).get("promiseOverdue"));
        assertEquals(30_000L, rows.get(1).get("disputed"));
        assertEquals(70_000L, rows.get(1).get("undisputedOverdue"));
        assertEquals("2026-11-15", rows.get(1).get("lastContact"));
        assertEquals("YES", rows.get(1).get("nextActionDue"));
        assertEquals(30_000L, w.get("totalDisputed"));

        assertThrows(PlatformException.Invalid.class, () -> e.act("fi", FiB1.DISPUTE, dsp.number(), "resolve", e.user));   // an outcome is required
        var done = e.engine.transition("fi", FiB1.DISPUTE, dsp.number(), "resolve", Map.of("outcome", "CUSTOMER_RIGHT"), e.user);
        assertEquals("CUSTOMER_RIGHT", done.data().get("outcome"));
        assertEquals(0L, svc.worklist("1000", asOf, null).get("totalDisputed"), "a resolved dispute no longer counts");
    }
}
