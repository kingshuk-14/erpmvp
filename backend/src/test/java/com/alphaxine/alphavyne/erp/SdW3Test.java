package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.api.SdW3;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService.Promise;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W3 Sales over the real hooks and services (in-memory stores): copy control, checking groups, shortage list, packing, batch and serial numbers, scheduling agreements, variants, exact line values and rejection on a foreign-currency order. */
class SdW3Test {
    static final class Fix {
        final CommercialW3Env e = CommercialW3Env.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA"), spare = e.material("Spare", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            for (String mt : new String[] {goods, spare}) e.create("mm", MmDocTypes.MATPLANT, m("material", mt, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L), m("poLine", 2L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", spare, "validFrom", "2026-01-01", "value", 2_000L), null);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("sd", kind, new Change(code, true, data), e.user); }

        Map<String, Object> hdr(Map<String, Object> extra) {
            Map<String, Object> h = m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
            h.putAll(extra);
            return h;
        }

        @SafeVarargs final Doc order(Map<String, Object> extra, Map<String, Object>... lines) { return e.create("sd", SdDocTypes.ORDER, hdr(extra), List.of(lines)); }

        Doc order(String material, long qty) { return order(Map.of(), m("material", material, "qty", qty, "uom", "EA")); }

        Doc confirmed(String material, long qty) { return e.act("sd", SdDocTypes.ORDER, order(material, qty).number(), "confirm", e.user); }

        Doc delivery(Doc order, Map<String, Object>... lines) { return e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", order.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(lines)); }
    }

    // ---- SD-034/039 exact values ----------------------------------------------------------------------------------------------------------

    @Test void exactLineValueAvoidsRoundingTheUnitPriceAndCarriesThroughDeliveryAndBilling() {
        Fix f = new Fix();
        String lic = f.e.material("Licence", "EA");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", lic, "validFrom", "2026-01-01", "value", 1_255L, "priceUnit", 100L), null);
        f.cfg(SdW1.CFG_PRICE_UNITS, true);
        Doc off = f.order(lic, 100);
        assertEquals(1_300L, off.amount(), "12.55 per unit rounds to 13 first: 13 x 100");
        f.cfg(SdW3.CFG_EXACT_VALUE, true);
        Doc on = f.order(lic, 100);
        assertEquals(1_255L, on.amount(), "1,255 per 100 units for 100 units");
        assertEquals(1_255L, Data.lng(Data.lines(on.data()).get(0), "lineValueExact"));
        Doc part = f.order(lic, 30);
        assertEquals(377L, part.amount(), "30 units: 376.5 rounds half up once");
        // graduated: first 2 units at 1,000, from 2 at 333: 3 units = 2,333 (the unit price 778 x 3 would give 2,334)
        String hrs = f.e.material("Hours", "EA");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", hrs, "validFrom", "2026-01-01", "value", 1_000L, "scaleType", "GRADUATED", "minQty", 0L, "toQty", 2L), null);
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", hrs, "validFrom", "2026-01-01", "value", 333L, "scaleType", "GRADUATED", "minQty", 2L), null);
        f.cfg(SdW1.CFG_GRADUATED, true);
        assertEquals(2_333L, f.order(hrs, 3).amount());
        f.cfg(SdW3.CFG_EXACT_VALUE, false);
        assertEquals(2_334L, f.order(hrs, 3).amount(), "switched off: the rounded unit price, as before");
    }

    @Test void exactValueOfStepsHandlesDiscountsAndUnknownSteps() {
        List<Map<String, Object>> steps = List.of(m("step", "PRICE", "unitPrice", 13L), m("step", "PRICE_UNIT", "perUnits", 100L, "pricePerUnits", 1_255L, "unitPrice", 13L), m("step", "DISCOUNT_PCT", "basisPoints", 1_000L, "unitAmount", -1L));
        assertEquals(1_130L, com.alphaxine.alphavyne.sd.internal.service.SdExactPrice.lineValue(steps, 100_000L), "1,255 less 10 % = 1,129.5 rounds half up");
        assertNull(com.alphaxine.alphavyne.sd.internal.service.SdExactPrice.lineValue(List.of(m("step", "PRICE", "unitPrice", 13L)), 1_000L), "a plain price has no exact value");
        assertNull(com.alphaxine.alphavyne.sd.internal.service.SdExactPrice.lineValue(List.of(m("step", "PRICE_UNIT", "perUnits", 100L, "pricePerUnits", 1_255L), m("step", "ROUNDING", "unitAmount", 1L)), 1_000L), "rounding steps keep the unit price");
    }

    // ---- SD-023 copy control -------------------------------------------------------------------------------------------------------------

    @Test void copyControlMakesTheNextDocumentByTheRuleAndFailsClosed() {
        Fix f = new Fix();
        Doc q = f.e.create("sd", SdDocTypes.QUOTATION, m("companyCode", "1000", "customer", f.customer, "plant", "1010", "docDate", "2026-11-19", "currency", "INR", "paymentTerms", "Net 30"),
                List.of(m("material", f.goods, "qty", 4L, "uom", "EA"), m("material", f.spare, "qty", 2L, "uom", "EA")));
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW3.copy("QUOTATION", q.number(), "ORDER", Map.of("storageLocation", "0001"), f.e.power3), "switched off");
        f.cfg(SdW3.CFG_COPY, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdW3.copy("QUOTATION", q.number(), "ORDER", Map.of("storageLocation", "0001"), f.e.power3), "no rule: refused");
        f.ref(SdW3.COPY_CONTROL, "QUOTATION-ORDER", Map.of("sourceKind", "QUOTATION", "targetKind", "ORDER", "copyLines", true, "priceMode", "REPRICE", "onceOnly", true, "allowedStatus", "DRAFT,SENT,ACCEPTED"));
        Map<String, Object> r = f.e.sdW3.copy("QUOTATION", q.number(), "ORDER", Map.of("storageLocation", "0001"), f.e.power3);
        Doc so = f.e.engine.get("sd", SdDocTypes.ORDER, (String) r.get("target"), f.e.user);
        assertEquals("DRAFT", so.status());
        assertEquals("QUOTATION:" + q.number(), Data.str(so.data(), "copiedFrom"));
        assertEquals(q.number(), Data.str(so.data(), "quotation"));
        assertEquals("Net 30", Data.str(so.data(), "paymentTerms"));
        assertEquals(2, Data.lines(so.data()).size());
        assertEquals(10_000L * 4 + 2_000L * 2, so.amount(), "repriced from the conditions");
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW3.copy("QUOTATION", q.number(), "ORDER", Map.of("storageLocation", "0001"), f.e.power3), "once only");
        // order to order with the open quantity only
        f.ref(SdW3.COPY_CONTROL, "ORDER-ORDER", Map.of("sourceKind", "ORDER", "targetKind", "ORDER", "copyLines", true, "priceMode", "COPY", "quantityMode", "OPEN"));
        Doc o = f.confirmed(f.goods, 10);
        Doc dl = f.delivery(o, m("soLine", 1L, "qty", 4L));
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Map<String, Object> again = f.e.sdW3.copy("ORDER", o.number(), "ORDER", Map.of(), f.e.power3);
        Doc repeat = f.e.engine.get("sd", SdDocTypes.ORDER, (String) again.get("target"), f.e.user);
        assertEquals(6_000L, Qty(repeat), "the 6 not yet delivered");
        f.cfg(SdW3.CFG_COPY, false);
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW3.copy("ORDER", o.number(), "ORDER", Map.of(), f.e.power3));
    }

    private static long Qty(Doc d) { return com.alphaxine.alphavyne.platform.common.records.Qty.milli(Data.lines(d.data()).get(0), "qty"); }

    // ---- SD-041 checking groups and SD-042 shortage list ----------------------------------------------------------------------------------

    @Test void checkingGroupsChangeTheScopeOfTheAvailabilityCheck() {
        Fix f = new Fix();
        Doc po = f.e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L, "deliveryDate", "2027-01-15")));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        assertEquals("SCHEDULED", f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000").status());
        f.ref(SdW3.CHECK_GROUP, "STK", Map.of("name", "Stock only", "scope", "STOCK", "includeOtherOrders", true));
        f.ref(SdW3.CHECK_GROUP, "NOCHK", Map.of("name", "No check", "scope", "NONE"));
        f.ref(SdW3.CHECK_GROUP, "LEAD", Map.of("name", "Supply plus 5 days", "scope", "STOCK_SUPPLY", "leadDays", 5L, "includeOtherOrders", true, "blockOnShortage", "YES"));
        f.ref(SdW1.MATSALES, f.goods, Map.of("checkingGroup", "STK"));
        assertEquals("SCHEDULED", f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000").status(), "groups are off: unchanged");
        f.cfg(SdW3.CFG_ATP_GROUPS, true);
        assertEquals("SHORT", f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000").status(), "stock only ignores the purchase order");
        f.e.refs.update("sd", SdW1.MATSALES, f.goods, new Change(f.goods, true, Map.of("checkingGroup", "NOCHK")), f.e.user);
        assertEquals("AVAILABLE", f.e.salesOrders.promise(f.goods, "1010", 900_000, null, null, "1000").status(), "no check at all");
        f.e.refs.update("sd", SdW1.MATSALES, f.goods, new Change(f.goods, true, Map.of("checkingGroup", "LEAD")), f.e.user);
        Promise p = f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000");
        assertEquals(LocalDate.parse("2027-01-20"), p.date(), "the supply date plus five days");
        // blocking override: YES refuses a shortage although sd.atp.block_on_shortage is off
        Doc big = f.order(f.goods, 500);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, big.number(), "confirm", f.e.user), "the group blocks");
    }

    @Test void shortageListAllocatesStockByRequestedDateAndShowsWhenSupplyCovers() {
        Fix f = new Fix();
        Doc a = f.e.act("sd", SdDocTypes.ORDER, f.order(Map.of("requestedDate", "2026-12-20"), m("material", f.goods, "qty", 80L, "uom", "EA")).number(), "confirm", f.e.user);
        Doc b = f.e.act("sd", SdDocTypes.ORDER, f.order(Map.of("requestedDate", "2026-12-01"), m("material", f.goods, "qty", 60L, "uom", "EA")).number(), "confirm", f.e.user);
        Doc po = f.e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L, "deliveryDate", "2027-01-15")));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Map<String, Object> r = f.e.sdW3.shortage("1000", "1010");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) (List<?>) r.get("rows");
        assertEquals(2, rows.size());
        assertEquals(b.number(), rows.get(0).get("order"), "the earlier requested date is served first");
        assertEquals("COVERED", rows.get(0).get("status"));
        assertEquals(0L, ((Number) rows.get(0).get("shortMilli")).longValue());
        assertEquals(40_000L, ((Number) rows.get(1).get("coveredMilli")).longValue());
        assertEquals(40_000L, ((Number) rows.get(1).get("shortMilli")).longValue());
        assertEquals("2027-01-15", rows.get(1).get("supplyDate"));
        assertEquals("LATE", rows.get(1).get("status"), "supply arrives after the requested date");
        assertEquals(1L, ((Number) r.get("shortLines")).longValue());
    }

    // ---- SD-049 packing ------------------------------------------------------------------------------------------------------------------

    @Test void packingChecksQuantitiesAndWeightsAndCanBeRequiredBeforeGoodsIssue() {
        Fix f = new Fix();
        Doc o = f.confirmed(f.goods, 10);
        Doc dl = f.delivery(o, m("soLine", 1L, "qty", 10L));
        Map<String, Object> h = m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-20");
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU1", "dlLine", 1L, "qty", 4L))), "switched off");
        f.cfg(SdW3.CFG_PACKING, true);
        f.ref(SdW3.PACKAGING, "BOX", Map.of("name", "Box", "tareG", 300L, "maxGrossG", 5_000L));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU1", "packaging", "BOX", "dlLine", 1L, "qty", 4L, "grossWeightG", 6_000L))), "above the box limit");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU1", "dlLine", 1L, "qty", 11L))), "more than delivered");
        Doc p1 = f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU1", "packaging", "BOX", "dlLine", 1L, "qty", 6L, "grossWeightG", 4_000L)));
        assertEquals(1L, Data.lng(p1.data(), "huCount"));
        assertEquals(4_000L, Data.lng(p1.data(), "totalGrossG"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU2", "dlLine", 1L, "qty", 5L))), "6 + 5 is more than the delivered 10");
        f.cfg(SdW3.CFG_PACKING_REQUIRED, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user), "nothing closed yet");
        f.e.engine.transition("sd", SdW3.PACKING, p1.number(), "close", Map.of(), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user), "6 of 10 packed");
        Doc p2 = f.e.create("sd", SdW3.PACKING, h, List.of(m("huId", "HU2", "dlLine", 1L, "qty", 4L, "grossWeightG", 1_500L)));
        f.e.engine.transition("sd", SdW3.PACKING, p2.number(), "close", Map.of(), f.e.user);
        assertEquals("POSTED", f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user).status());
        Map<String, Object> list = f.e.sdW3.packingList(dl.number());
        assertEquals(2L, ((Number) list.get("handlingUnits")).longValue());
        assertEquals(5_500L, ((Number) list.get("totalGrossG")).longValue());
    }

    // ---- SD-050 batch and serial numbers ------------------------------------------------------------------------------------------------

    @Test void batchAndSerialNumbersAreRequiredUniqueAndSplittable() {
        Fix f = new Fix();
        f.ref(SdW3.TRACKING, f.goods, Map.of("batchManaged", true, "serialManaged", true));
        Doc o = f.confirmed(f.goods, 3);
        Doc plain = f.delivery(o, m("soLine", 1L, "qty", 3L));   // switched off: nothing is checked
        f.e.act("sd", SdDocTypes.DELIVERY, plain.number(), "cancel", f.e.user);
        f.cfg(SdW3.CFG_TRACKING, true);
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 3L)), "batch and serials are missing");
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 3L, "batch", "B1", "serials", "S1 S2")), "two serial numbers for three units");
        Doc dl = f.delivery(o, m("soLine", 1L, "qty", 2L, "batch", "B1", "serials", "S1,S2"), m("soLine", 1L, "qty", 1L, "batch", "B2", "serials", "S3"));
        assertEquals(2, Data.lines(dl.data()).size(), "a batch split names the order line once for each batch");
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 1L, "batch", "B3", "serials", "S2")), "S2 is on a live delivery");
        assertEquals("POSTED", f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user).status());
        List<Object> trace = f.e.sdW3.serialTrace("S3");
        assertEquals(1, trace.size());
        assertEquals("B2", ((Map<?, ?>) trace.get(0)).get("batch"));
        Doc o2 = f.confirmed(f.goods, 1);
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o2, m("soLine", 1L, "qty", 1L, "batch", "B9", "serials", "S1")), "S1 already left");
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 4L, "batch", "B1", "serials", "S7 S8 S9 S10")), "more than the open quantity");
    }

    // ---- SD-027 scheduling agreements --------------------------------------------------------------------------------------------------

    @Test void schedulingAgreementReleasesDueLinesIntoOrdersOnce() {
        Fix f = new Fix();
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "validFrom", "2026-12-01", "validTo", "2027-03-31", "currency", "INR", "customerRef", "AGR-7");
        List<Map<String, Object>> lines = List.of(m("material", f.goods, "uom", "EA", "date", "2026-12-10", "qty", 5L), m("material", f.spare, "uom", "EA", "date", "2026-12-10", "qty", 3L), m("material", f.goods, "uom", "EA", "date", "2027-02-01", "qty", 7L));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW3.SCHED_AGR, h, lines), "switched off");
        f.cfg(SdW3.CFG_SCHED_AGR, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW3.SCHED_AGR, h, List.of(m("material", f.goods, "uom", "EA", "date", "2028-01-01", "qty", 1L))), "outside the validity");
        Doc sa = f.e.create("sd", SdW3.SCHED_AGR, h, lines);
        f.e.act("sd", SdW3.SCHED_AGR, sa.number(), "activate", f.e.user);
        Doc rel = f.e.engine.transition("sd", SdW3.SCHED_AGR, sa.number(), "release", m("asOf", "2026-12-15"), f.e.user);
        List<Map<String, Object>> ls = Data.lines(rel.data());
        String order = Data.str(ls.get(0), "releasedOrder");
        assertNotNull(order);
        assertEquals(order, Data.str(ls.get(1), "releasedOrder"), "both lines of one date go on one order");
        assertNull(Data.str(ls.get(2), "releasedOrder"), "the February line is not due");
        Doc so = f.e.engine.get("sd", SdDocTypes.ORDER, order, f.e.user);
        assertEquals("AGR-7", Data.str(so.data(), "customerPO"));
        assertEquals("2026-12-10", Data.str(so.data(), "requestedDate"));
        assertEquals(2, Data.lines(so.data()).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdW3.SCHED_AGR, sa.number(), "release", m("asOf", "2026-12-15"), f.e.user), "nothing left to release");
        Doc later = f.e.engine.transition("sd", SdW3.SCHED_AGR, sa.number(), "release", m("asOf", "2027-02-01"), f.e.user);
        assertNotNull(Data.str(Data.lines(later.data()).get(2), "releasedOrder"));
    }

    // ---- SD-029 variants -----------------------------------------------------------------------------------------------------------------

    @Test void variantConfigurationIsCheckedAndSurchargesCanBeAddedToThePrice() {
        Fix f = new Fix();
        f.ref(SdW3.VARIANT_CHAR, "W-COL", Map.of("material", f.goods, "characteristic", "COLOUR", "required", true, "values", "RED=0,BLUE=500"));
        f.ref(SdW3.VARIANT_CHAR, "W-SIZE", Map.of("material", f.goods, "characteristic", "SIZE", "values", "S=0,L=1200"));
        f.ref(SdW3.VARIANT_RULE, "R1", Map.of("material", f.goods, "ifCharacteristic", "COLOUR", "ifValue", "BLUE", "effect", "EXCLUDES", "thenCharacteristic", "SIZE", "thenValue", "S"));
        Doc off = f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "configuration", "COLOUR=GREEN"));
        assertEquals(10_000L, off.amount(), "switched off: the configuration is only text");
        f.cfg(SdW3.CFG_VARIANTS, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "configuration", "COLOUR=GREEN")), "not an allowed value");
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "configuration", "SIZE=L")), "colour is required");
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "configuration", "COLOUR=BLUE;SIZE=S")), "excluded by rule");
        Doc ok = f.order(Map.of(), m("material", f.goods, "qty", 2L, "uom", "EA", "configuration", "colour=blue;size=l"));
        assertEquals(1_700L, Data.lng(Data.lines(ok.data()).get(0), "configSurcharge"));
        assertEquals(20_000L, ok.amount(), "the price is untouched while sd.config.add_surcharge is off");
        f.cfg(SdW3.CFG_VARIANT_PRICE, true);
        Doc priced = f.order(Map.of(), m("material", f.goods, "qty", 2L, "uom", "EA", "configuration", "COLOUR=BLUE;SIZE=L"));
        assertEquals(10_000L + 1_700L, Data.lng(Data.lines(priced.data()).get(0), "unitPrice"));
        assertEquals(2 * 11_700L, priced.amount());
        List<String> errors = new ArrayList<>();
        assertEquals(500L, f.e.sdW3.checkConfiguration(f.goods, "COLOUR=BLUE", errors, ""));
        assertTrue(errors.isEmpty());
        assertEquals(0L, f.e.sdW3.checkConfiguration(f.spare, "", errors, ""), "a material without characteristics needs none");
        f.e.sdW3.checkConfiguration(f.spare, "X=1", errors, "");
        assertFalse(errors.isEmpty());
    }

    // ---- SD-020 rejection on a foreign-currency order -----------------------------------------------------------------------------------

    @Test void aLineOfAForeignCurrencyOrderCanBeRejectedWhenAllowed() {
        Fix f = new Fix();
        f.cfg("sd.fx.enabled", true);
        f.e.p.md().createRate(new com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-11-19"), new java.math.BigDecimal("80")), "test");
        for (String mt : new String[] {f.goods, f.spare}) f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", mt, "validFrom", "2026-01-01", "value", 50_000L, "currency", "USD"), null);
        f.cfg(SdW1.CFG_LINE_BLOCKS, true);
        f.ref(SdB2.REASON, "NOBUDGET", Map.of("name", "No budget", "reasonKind", "REJECTION"));
        Map<String, Object> h = f.hdr(Map.of("currency", "USD"));
        Doc o = f.e.create("sd", SdDocTypes.ORDER, h, List.of(m("material", f.goods, "qty", 1L, "uom", "EA"), m("material", f.spare, "qty", 1L, "uom", "EA")));
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "line_block", m("line", 2L, "what", "REJECTION", "reasonCode", "NOBUDGET"), f.e.user), "refused while the flag is off");
        f.cfg(SdW3.CFG_FX_REJECT, true);
        Doc after = f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "line_block", m("line", 2L, "what", "REJECTION", "reasonCode", "NOBUDGET"), f.e.user);
        assertEquals("NOBUDGET", Data.str(Data.lines(after.data()).get(1), "rejectionReason"));
        assertEquals(50_000L, Data.lng(after.data(), "amountAfterRejection"), "USD 500 remains");
        assertEquals(50_000L * 80, Data.lng(after.data(), "amountLocal"), "in the company currency at the document rate");
    }
}
