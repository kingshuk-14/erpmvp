package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPriceChange;
import com.alphaxine.alphavyne.co.api.InventoryRevaluation;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Integration of wave W3: the standard price change of Controlling (CO-073) revalues REAL Materials stock through the adapter app.MmInventoryRevaluation and posts through a Finance event; fail closed until Finance has the event. */
class IntegrationInventoryRevaluationW3Test {
    static final class Fix {
        final IntegrationW3Env e = IntegrationW3Env.inMemory();
        final String goods = e.material("Widget", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", goods, "qty", 100L, "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
            Map<String, Object> d = m("material", goods, "plant", "1010", "companyCode", "1000", "costingDate", "2026-11-01", "currency", "INR", "materialUnit", 900L, "activityUnit", 300L, "totalUnit", 1_200L);
            e.p.records().of("co").insert(new Doc(0, CoDocTypes.ESTIMATE, "EST-1", "1000", "RELEASED", null, LocalDate.parse("2026-11-01"), "INR", 1_200L, d, "t", Instant.now(), "t", Instant.now(), 0));
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc change() { return e.create("co", CoPriceChange.DOC, m("companyCode", "1000", "plant", "1010", "postingDate", "2026-11-30", "currency", "INR"), null); }

        Doc post(Doc d) { return e.engine.transition("co", CoPriceChange.DOC, d.number(), "post", Map.of(), e.user); }

        long unit() { return e.stock.unitPrice(goods, "1010"); }
    }

    @Test void thePriceChangeIsRefusedWhileMaterialsRevaluationIsOffAndWhileFinanceHasNoEventAndMovesNothingThen() {
        Fix f = new Fix();
        f.cfg(CoPriceChange.CFG_ENABLED, true);
        Doc d = f.change();
        assertEquals(1_000L, f.unit());
        assertFalse(f.e.revaluers.get(0).available(), "mm.revaluation.enabled is off");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.post(d)).getMessage().contains("not available yet"));
        f.cfg(MmW3.CFG_REVAL, true);
        assertTrue(f.e.revaluers.get(0).available());
        assertThrows(PlatformException.Conflict.class, () -> f.post(d), "no event configured");
        f.cfg(MmW3Service.CFG_REVAL_EVENT, "MM_REVALUATION");
        assertThrows(PlatformException.Conflict.class, () -> f.post(d), "the event does not exist in Finance");
        f.e.defineRevaluationEvent("MM_REVALUATION");
        assertThrows(PlatformException.Conflict.class, () -> f.post(d), "the accounts are not mapped");
        assertEquals(1_000L, f.unit(), "the stock price never moved");
        assertEquals(0L, f.e.ledgerNet.getAsLong());
    }

    @Test void withTheEventAndAccountsTheStockIsRevaluedOnceAndTheLedgerFollows() {
        Fix f = new Fix();
        f.cfg(CoPriceChange.CFG_ENABLED, true); f.cfg(MmW3.CFG_REVAL, true); f.cfg(MmW3Service.CFG_REVAL_EVENT, "MM_REVALUATION");
        f.e.defineRevaluationEvent("MM_REVALUATION");
        f.e.rule("MM_REVALUATION", "STOCK_VALUE", "150300"); f.e.rule("MM_REVALUATION", "REVAL_GAIN", "410100"); f.e.rule("MM_REVALUATION", "REVAL_LOSS", "551100");
        long stockAcct = f.e.ledgerBalance.applyAsLong("150300"), gain = f.e.ledgerBalance.applyAsLong("410100");
        Doc posted = f.post(f.change());
        assertEquals("POSTED", posted.status());
        assertEquals(1_200L, f.unit(), "the standard price is the estimate");
        assertEquals(20_000L, Data.lng(posted.data(), "total"));
        assertEquals(stockAcct + 20_000L, f.e.ledgerBalance.applyAsLong("150300"), "stock value up by 100 x 2.00");
        assertEquals(gain - 20_000L, f.e.ledgerBalance.applyAsLong("410100"));
        assertEquals(0L, f.e.ledgerNet.getAsLong());
        // the revaluation is one posted Materials document, linked to the price change
        List<?> docs = (List<?>) posted.data().get("revaluationDocuments");
        assertEquals(1, docs.size());
        String rvl = Data.str((Map<String, Object>) docs.get(0), "document");
        assertEquals("POSTED", f.e.p.records().of("mm").find(MmW3.REVALUATION, rvl).orElseThrow().status());
        // the same source again returns the same document and moves nothing more
        var port = f.e.revaluers.get(0);
        var req = new InventoryRevaluation.Request("1000", f.goods, "1010", 1_200L, 100_000L, 20_000L, LocalDate.parse("2026-11-30"), "co", CoPriceChange.DOC, posted.number() + "-" + f.goods, "x", "u");
        assertEquals(rvl, port.revalue(req).documentNumber());
        assertEquals(stockAcct + 20_000L, f.e.ledgerBalance.applyAsLong("150300"));
    }

    @Test void aPriceChangeIsNeverReversedAndADifferentCalculatedAmountRefuses() {
        Fix f = new Fix();
        f.cfg(CoPriceChange.CFG_ENABLED, true); f.cfg(MmW3.CFG_REVAL, true); f.cfg(MmW3Service.CFG_REVAL_EVENT, "MM_REVALUATION");
        f.e.defineRevaluationEvent("MM_REVALUATION");
        f.e.rule("MM_REVALUATION", "STOCK_VALUE", "150300"); f.e.rule("MM_REVALUATION", "REVAL_GAIN", "410100"); f.e.rule("MM_REVALUATION", "REVAL_LOSS", "551100");
        var port = f.e.revaluers.get(0);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> port.revalue(new InventoryRevaluation.Request("1000", f.goods, "1010", 1_200L, 90_000L, 20_000L, LocalDate.parse("2026-11-30"), "co", CoPriceChange.DOC, "X-0", "x", "u"))).getMessage().contains("stock moved"), "stale quantity refuses before anything moves");
        assertEquals(1_000L, f.unit());
        Doc posted = f.post(f.change());
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("co", CoPriceChange.DOC, posted.number(), "reverse", m("reason", "oops"), f.e.user)).getMessage().contains("not reversed"));
        // the amount check runs after Materials posted and relies on the caller's transaction to roll everything back (no transaction in this in-memory test: only the refusal is asserted)
        assertThrows(PlatformException.Conflict.class, () -> port.revalue(new InventoryRevaluation.Request("1000", f.goods, "1010", 1_500L, 100_000L, 99_999L, LocalDate.parse("2026-11-30"), "co", CoPriceChange.DOC, "X-1", "x", "u")), "MM computes 50,000, the caller said 99,999");
    }
}
