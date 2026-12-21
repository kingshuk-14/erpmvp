package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP-06 (CR-03): foreign-currency sales orders. Figures: 2 pieces at USD 500.00 = USD 1,000.00 per order (100,000 minor units). AR 150100, bank 160200, realised gain 420500, loss 550900.
 * Passes on the stand-in harness (in-memory stores); the PostgreSQL run is PostgresFxTest.
 */
class Wave8FxOrderTest {
    static final String AR = "150100", BANK = "160200", GAIN = "420500", LOSS = "550900";

    static final class F {
        final O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        final ErpEnv e = f.e;
        final String cust = e.partner("CUSTOMER");   // no customer discount in the fixture

        F(boolean fxOn) {
            if (fxOn) e.p.config().values.put("sd.fx.enabled", true);
            e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", f.goods, "validFrom", "2026-01-01", "value", 50_000L, "currency", "USD"), null);   // USD 500.00 per piece
        }

        void creditProfile(long limit, String mode) { e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new ReferenceService.Change(cust, true, Map.of("limit", limit, "mode", mode)), e.user); }

        void rate(String date, String rate) { e.p.md().createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse(date), new BigDecimal(rate)), "test"); }

        Doc order(String rate, Object qty) {
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "USD");
            if (rate != null) h.put("rate", rate);
            return e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", f.goods, "qty", qty, "uom", "EA")));
        }

        Doc billing(Doc delivery, String rate, String date) {
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "delivery", delivery.number(), "docDate", date);
            if (rate != null) h.put("rate", rate);
            Doc b = e.create("sd", SdDocTypes.BILLING, h, List.of(ErpEnv.m("dlLine", 1L, "qty", 2L)));
            return e.act("sd", SdDocTypes.BILLING, b.number(), "post", e.user);
        }

        /** An order of 2 pieces, confirmed, delivered and billed at {@code billRate}; returns the posted billing document. */
        Doc invoice(String orderRate, String billRate) {
            Doc o = e.act("sd", SdDocTypes.ORDER, order(orderRate, 2L).number(), "confirm", e.user);
            Doc dl = e.act("sd", SdDocTypes.DELIVERY, e.sdFlows.deliveryFromOrder(o.number(), null, null, e.user).number(), "post_gi", e.user);
            return billing(dl, billRate, "2026-11-20");
        }

        Doc receipt(String rate, long amount) {
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", cust, "postingDate", "2026-11-25", "currency", "USD", "amount", amount);
            if (rate != null) h.put("rate", rate);
            Doc r = e.create("fi", FiDocTypes.CUSTRECEIPT, h, null);
            return e.act("fi", FiDocTypes.CUSTRECEIPT, r.number(), "post", e.user);
        }

        long bal(String account) { return e.ledgerBalance.applyAsLong(account); }
    }

    // ---- flag off ----------------------------------------------------------------------------------------------------------------------

    @Test void withTheFlagOffAForeignCurrencyOrderIsRefusedWithTheCurrentMessage() {
        F x = new F(false);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> x.order("83.5", 2L));
        assertTrue(ex.getMessage().contains("foreign-currency orders are not supported yet"), ex.getMessage());
        assertThrows(PlatformException.Invalid.class, () -> x.receipt("83.5", 100_00L));
    }

    @Test void withTheFlagOffAnInrFlowIsTheSameAsWithTheFlagExplicitlyOffAndCarriesNoRateData() {
        List<String> chains = new java.util.ArrayList<>();
        for (boolean explicit : new boolean[] {false, true}) {
            F x = new F(false);
            if (explicit) x.e.p.config().values.put("sd.fx.enabled", false);
            Doc o = x.e.act("sd", SdDocTypes.ORDER, x.f.order(2L, null).number(), "confirm", x.e.user);
            assertNull(o.data().get("docRate"));
            assertNull(o.data().get("amountLocal"));
            Doc dl = x.e.act("sd", SdDocTypes.DELIVERY, x.e.sdFlows.deliveryFromOrder(o.number(), null, null, x.e.user).number(), "post_gi", x.e.user);
            Doc b = x.f.billed(dl, 0L);
            assertNull(b.data().get("docRate"));
            chains.add(String.join(",", x.e.ledgerChain.get().stream().map(s -> s.substring(s.lastIndexOf('|'))).toList()));
        }
        assertEquals(chains.get(0), chains.get(1));
    }

    // ---- order: rate, amounts, exposure -------------------------------------------------------------------------------------------------

    @Test void aUsdOrderCarriesTheTypedRateAndItsInrValue() {
        F x = new F(true);
        Doc o = x.order("83.50", 2L);
        assertEquals("USD", o.currency());
        assertEquals(100_000L, o.amount(), "the order is priced in USD: 2 x 500.00");
        assertEquals("83.5", Data.str(o.data(), "docRate"));
        assertEquals("M", Data.str(o.data(), "rateType"));
        assertEquals("ENTERED", Data.str(o.data(), "rateSource"));
        assertEquals(8_350_000L, Data.lng(o.data(), "amountLocal"), "1,000.00 USD x 83.50 = 83,500.00 INR");
    }

    @Test void aBlankRateIsTakenFromTheRateTableAndNoRateIsRefused() {
        F x = new F(true);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> x.order(null, 2L));
        assertTrue(ex.getMessage().contains("No exchange rate USD to INR"), ex.getMessage());
        x.rate("2026-11-18", "84.25");
        Doc o = x.order(null, 2L);
        assertEquals("MASTER_DATA", Data.str(o.data(), "rateSource"));
        assertEquals(8_425_000L, Data.lng(o.data(), "amountLocal"));
        assertThrows(PlatformException.Invalid.class, () -> x.order("0", 2L));
        assertThrows(PlatformException.Invalid.class, () -> x.order("abc", 2L));
        assertThrows(PlatformException.Invalid.class, () -> x.order("1.12345678901", 2L), "more than 10 decimals");
    }

    @Test void anAmountConditionWithoutACurrencyNeverPricesAForeignOrder() {
        F x = new F(true);
        x.e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "DISCOUNT_AMT", "material", x.f.goods, "validFrom", "2026-01-01", "value", 99_000L), null);   // 990.00 in the company currency
        assertEquals(100_000L, x.order("83.5", 2L).amount(), "the INR amount discount is ignored for a USD order");
    }

    @Test void creditExposureIsCheckedInInrAtTheOrderRate() {
        F x = new F(true);
        x.creditProfile(8_000_000L, "BLOCK");   // limit INR 80,000.00
        Doc o = x.e.act("sd", SdDocTypes.ORDER, x.order("83.50", 2L).number(), "confirm", x.e.user);   // USD 1,000.00 = INR 83,500.00
        assertEquals("BLOCKED", Data.str(o.data(), "creditStatus"));
        assertEquals(8_350_000L, Data.lng(o.data(), "creditExposure"), "the exposure is the INR value, not the 100,000 USD minor units");
        assertEquals(8_000_000L, Data.lng(o.data(), "creditLimit"));
    }

    @Test void theSameOrderAtALowerRateStaysUnderTheInrLimit() {
        F x = new F(true);
        x.creditProfile(8_000_000L, "BLOCK");
        Doc ok = x.e.act("sd", SdDocTypes.ORDER, x.order("79.00", 2L).number(), "confirm", x.e.user);
        assertEquals("OK", Data.str(ok.data(), "creditStatus"), "USD 1,000.00 at 79.00 = INR 79,000.00 is under the 80,000.00 limit");
        assertEquals(7_900_000L, Data.lng(ok.data(), "creditExposure"));
    }

    @Test void openOrdersCountAtTheirOwnRatesInTheExposure() {
        F x = new F(true);
        x.creditProfile(100_000_000L, "BLOCK");
        x.e.act("sd", SdDocTypes.ORDER, x.order("83.00", 2L).number(), "confirm", x.e.user);
        assertEquals(8_300_000L, x.e.salesOrders.openOrderValue("1000", x.cust, "none"));
    }

    // ---- invoice and receipt ----------------------------------------------------------------------------------------------------------------

    @Test void theInvoicePostsInInrAtTheBillingRateAndStockLeavesAtCostInInr() {
        F x = new F(true);
        long cogsBefore = x.bal("510700");
        Doc b = x.invoice("83.50", "84.00");
        assertEquals("USD", b.currency());
        assertEquals(100_000L, b.amount());
        assertEquals("84", Data.str(b.data(), "docRate"));
        assertEquals(8_400_000L, Data.lng(b.data(), "amountLocal"));
        assertEquals(8_400_000L, x.bal(AR), "AR in INR at the document rate");
        assertEquals(2 * 4_000L, x.bal("510700") - cogsBefore, "cost of sales is 2 x 40.00 in INR");
    }

    @Test void aReceiptAtAnotherRatePostsTheRealisedGainPerInvoice() {
        F x = new F(true);
        x.invoice("83.50", "84.00");   // INR 84,000.00 booked
        Doc r = x.receipt("85.00", 100_000L);   // USD 1,000.00 collected at 85 = INR 85,000.00
        assertEquals("85", Data.str(r.data(), "docRate"));
        Doc applied = x.e.engine.transition("fi", FiDocTypes.CUSTRECEIPT, r.number(), "apply", Map.of(), x.e.user);
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertEquals(0L, x.bal(AR), "invoice and receipt both cleared");
        assertEquals(-100_000L, x.bal(GAIN), "realised gain 1,000.00 INR on the right key");
        @SuppressWarnings("unchecked") Map<String, Object> app = ((List<Map<String, Object>>) applied.data().get("applications")).get(0);
        @SuppressWarnings("unchecked") List<Map<String, Object>> fx = (List<Map<String, Object>>) app.get("realisedFx");
        assertEquals(1, fx.size());
        assertEquals(100_000L, ((Number) fx.get(0).get("gainLoss")).longValue());
        assertEquals(8_400_000L, ((Number) fx.get(0).get("bookedLocal")).longValue());
        assertEquals(8_500_000L, ((Number) fx.get(0).get("settledLocal")).longValue());
    }

    @Test void twoInvoicesAtDifferentRatesGetTheirOwnGainAndLossNotANetFigure() {
        F x = new F(true);
        x.invoice("83.50", "84.00");   // INR 84,000.00
        x.invoice("83.50", "86.00");   // INR 86,000.00
        Doc r = x.receipt("85.00", 200_000L);   // USD 2,000.00 = INR 170,000.00
        Doc applied = x.e.engine.transition("fi", FiDocTypes.CUSTRECEIPT, r.number(), "apply", Map.of(), x.e.user);
        assertEquals(0L, x.bal(AR));
        assertEquals(-100_000L, x.bal(GAIN), "invoice 1: 85,000 settled against 84,000 booked");
        assertEquals(100_000L, x.bal(LOSS), "invoice 2: 85,000 settled against 86,000 booked");
        @SuppressWarnings("unchecked") List<Map<String, Object>> fx = (List<Map<String, Object>>) ((List<Map<String, Object>>) applied.data().get("applications")).get(0).get("realisedFx");
        assertEquals(List.of(100_000L, -100_000L), fx.stream().map(m -> ((Number) m.get("gainLoss")).longValue()).toList());
    }

    @Test void applyingByDefaultTakesOnlyTheInvoicesInTheCurrencyOfTheReceipt() {
        F x = new F(true);
        // an older INR invoice of the same customer (found on PostgreSQL: oldest-first used to pick it up and the clearing failed with "different currencies")
        Doc o = x.e.act("sd", SdDocTypes.ORDER, x.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", x.cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-01", "currency", "INR"),
                List.of(ErpEnv.m("material", x.f.goods, "qty", 2L, "uom", "EA"))).number(), "confirm", x.e.user);
        Doc dl = x.e.act("sd", SdDocTypes.DELIVERY, x.e.sdFlows.deliveryFromOrder(o.number(), null, null, x.e.user).number(), "post_gi", x.e.user);
        x.f.billed(dl, 0L);
        long inr = x.bal(AR);
        x.invoice("83.50", "84.00");
        Doc r = x.receipt("85.00", 100_000L);
        Doc applied = x.e.engine.transition("fi", FiDocTypes.CUSTRECEIPT, r.number(), "apply", Map.of(), x.e.user);
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertEquals(inr, x.bal(AR), "the INR invoice is still open, the USD one is cleared");
    }

    @Test void aPartialPaymentStaysInUsdAndTheInrResidualKeepsTheInvoiceRate() {
        F x = new F(true);
        x.invoice("83.50", "84.00");   // USD 1,000.00 = INR 84,000.00
        Doc r = x.receipt("85.00", 40_000L);   // USD 400.00 = INR 34,000.00
        Doc applied = x.e.engine.transition("fi", FiDocTypes.CUSTRECEIPT, r.number(), "apply", Map.of(), x.e.user);
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        // 400.00 of the invoice cleared: booked 33,600.00 against 34,000.00 collected = gain 400.00; the residual USD 600.00 stays at INR 50,400.00
        assertEquals(5_040_000L, x.bal(AR), "residual 600.00 USD x 84.00 stays in the ledger at the invoice rate");
        assertEquals(-40_000L, x.bal(GAIN));
    }

    @Test void aReceiptWithNoRateAnywhereIsRefusedAndOneInInrWithARateToo() {
        F x = new F(true);
        assertThrows(PlatformException.Invalid.class, () -> x.receipt(null, 100_000L));
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", x.cust, "postingDate", "2026-11-25", "currency", "INR", "amount", 100_00L, "rate", "1");
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("fi", FiDocTypes.CUSTRECEIPT, h, null));
    }

    @Test void aCreditMemoReversesTheSaleAtTheRateOfTheInvoice() {
        F x = new F(true);
        Doc b = x.invoice("83.50", "84.00");
        Doc rt = x.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", b.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-22", "reason", "test"), List.of(ErpEnv.m("billingLine", 1L, "qty", 1L)));
        x.e.act("sd", SdDocTypes.RETURN, rt.number(), "receive", x.e.user);
        Doc cm = x.e.create("sd", SdDocTypes.CREDIT_MEMO, ErpEnv.m("companyCode", "1000", "returnDoc", rt.number(), "docDate", "2026-11-22"), List.of(ErpEnv.m("billingLine", 1L, "qty", 1L)));
        assertEquals("84", Data.str(cm.data(), "docRate"));
        x.e.act("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "post", x.e.user);
        assertEquals(4_200_000L, x.bal(AR), "half the invoice credited at 84.00: USD 500.00 = INR 42,000.00");
    }

    @Test void exportSupplyAndLutCarryFromTheOrderToTheInvoice() {
        F x = new F(true);
        Doc o = x.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", x.cust, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "USD", "rate", "83.5",
                "exportSupply", true, "lutRef", "LUT-ARN-DEMO-1"), List.of(ErpEnv.m("material", x.f.goods, "qty", 2L, "uom", "EA")));
        x.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", x.e.user);
        Doc dl = x.e.act("sd", SdDocTypes.DELIVERY, x.e.sdFlows.deliveryFromOrder(o.number(), null, null, x.e.user).number(), "post_gi", x.e.user);
        Doc b = x.billing(dl, "84", "2026-11-20");
        assertEquals(true, b.data().get("exportSupply"));
        assertEquals("LUT-ARN-DEMO-1", Data.str(b.data(), "lutRef"));
        assertFalse(Data.bool(x.order("83.5", 2L).data(), "exportSupply"));
    }
}
