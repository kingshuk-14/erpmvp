package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-010: quote costing from the cost and margin of past deliveries, via the provider SPI with the statistical baseline. */
class QuoteCostingTest {
    private static void sell(SalesExtFixture f, String customer, long qty, long price) {
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(customer, null, qty, price).number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
    }

    @Test
    @SuppressWarnings("unchecked")
    void noHistoryGivesNoSuggestionAndNoGuess() {
        SalesExtFixture f = new SalesExtFixture();
        Map<String, Object> s = f.e.costing.suggest(f.goods, f.customer, 10L, "INR");
        assertEquals("NO_HISTORY", s.get("status"));
        assertEquals(0L, ((Number) s.get("suggestedUnitPrice")).longValue());
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.suggest(" ", null, 1L, null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void thePriceIsCostOverOneMinusTheCustomersOwnAverageMarginAndItIsDeterministic() {
        SalesExtFixture f = new SalesExtFixture();   // unit cost of goods: 40.00 (purchase price)
        sell(f, f.customer, 10, 8_000L);   // margin 50%
        sell(f, f.customer, 10, 6_667L);   // margin about 40%
        sell(f, f.other, 10, 10_000L);     // margin 60%
        Map<String, Object> s = f.e.costing.suggest(f.goods, f.customer, 10L, "INR");
        assertEquals("OK", s.get("status"));
        assertEquals("CUSTOMER_HISTORY", s.get("basis"));
        assertEquals(4_000L, ((Number) s.get("unitCost")).longValue());
        assertEquals(3, ((Number) s.get("samples")).intValue());
        long price = ((Number) s.get("suggestedUnitPrice")).longValue();
        assertTrue(price > 6_900 && price < 7_500, "cost 40.00 over (1 - ~45%): " + price);
        assertTrue(((Number) s.get("lowUnitPrice")).longValue() <= price && price <= ((Number) s.get("highUnitPrice")).longValue(), "inside the 25th-75th percentile range");
        assertEquals("MEDIUM", s.get("confidence"));
        assertEquals(s, f.e.costing.suggest(f.goods, f.customer, 10L, "INR"), "deterministic");
        // a customer with fewer than two sales falls back to all history
        assertEquals("ALL_HISTORY", f.e.costing.suggest(f.goods, f.other, 10L, "INR").get("basis"));
        // the configured minimum margin raises the floor
        f.e.p.config().values.put("sd.costing.min_margin_bp", 7_000L);
        assertEquals(13_333L, ((Number) f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("suggestedUnitPrice")).longValue(), "40.00 / (1 - 70%)");
        assertTrue(((List<String>) f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("notes")).stream().anyMatch(n -> n.contains("minimum")));
        f.e.p.config().values.put("sd.costing.provider", "NOPE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.suggest(f.goods, f.customer, 10L, "INR"));
    }

    private Doc quote(SalesExtFixture f, String customer, String material, long qty, Long price) {
        Map<String, Object> line = ErpEnv.m("material", material, "qty", qty, "uom", "EA");
        if (price != null) line.put("unitPrice", price);
        return f.e.create("sd", SdDocTypes.QUOTATION, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "docDate", "2026-11-19", "validUntil", "2026-12-31", "currency", "INR"), List.of(line));
    }

    @Test
    @SuppressWarnings("unchecked")
    void thePriceCanBeWrittenIntoADraftQuotationLineAndWinLossAndVolumeAreReported() {
        SalesExtFixture f = new SalesExtFixture();
        Doc noHistory = quote(f, f.customer, f.goods, 10, null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.costing.applyToQuotation(noHistory.number(), 1, "tester"), "no history, no guess");
        sell(f, f.customer, 5, 8_000L); sell(f, f.customer, 5, 7_000L); sell(f, f.customer, 15, 6_000L); sell(f, f.other, 10, 5_500L);
        Doc q = quote(f, f.customer, f.goods, 10, null);
        Doc priced = f.e.costing.applyToQuotation(q.number(), 1, "tester");
        Map<String, Object> line = com.alphaxine.alphavyne.platform.common.records.Data.lines(priced.data()).get(0);
        long suggested = ((Number) f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("suggestedUnitPrice")).longValue();
        assertEquals(suggested, ((Number) line.get("unitPrice")).longValue(), "the suggestion is in the line");
        assertTrue(String.valueOf(line.get("costingNote")).contains("tester"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.costing.applyToQuotation(q.number(), 3, "tester"), "no such line");
        f.e.act("sd", SdDocTypes.QUOTATION, q.number(), "send", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.costing.applyToQuotation(q.number(), 1, "tester"), "only drafts");
        // win/loss of own quotations
        f.e.act("sd", SdDocTypes.QUOTATION, q.number(), "accept", f.e.user);
        Doc lost = quote(f, f.customer, f.goods, 10, 9_000L);
        f.e.act("sd", SdDocTypes.QUOTATION, lost.number(), "send", f.e.user);
        f.e.engine.transition("sd", SdDocTypes.QUOTATION, lost.number(), "reject", Map.of("reason", "too dear"), f.e.user);
        Map<String, Object> out = (Map<String, Object>) f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("quoteOutcomes");
        assertEquals(1L, out.get("won"));
        assertEquals(1L, out.get("lost"));
        assertEquals("50.0", out.get("winRatePct"));
        assertEquals(9_000L, out.get("averageLostUnitPrice"));
        Map<String, Object> vol = (Map<String, Object>) f.e.costing.suggest(f.goods, f.customer, 10L, "INR").get("volumeBands");
        assertEquals("OK", vol.get("status"));
        assertTrue(((Number) vol.get("belowMedianAverageUnitPrice")).longValue() > ((Number) vol.get("atOrAboveMedianAverageUnitPrice")).longValue(), "larger sales were sold cheaper");
    }
}
