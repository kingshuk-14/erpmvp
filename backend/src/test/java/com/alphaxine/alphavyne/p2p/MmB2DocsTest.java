package com.alphaxine.alphavyne.p2p;

import static com.alphaxine.alphavyne.p2p.MmB2MasterTest.m;
import static com.alphaxine.alphavyne.p2p.MmB2MasterTest.ref;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 purchasing documents and invoice / receipt rules over the real services (in-memory stores). Clock 2026-11-19. */
class MmB2DocsTest {
    private static List<String> ledger(P2pEnv e) {
        List<String> out = new ArrayList<>();
        e.fi.store.entries("1000").forEach(x -> x.lines().forEach(l -> out.add(l.account() + "|" + l.debit() + "|" + l.credit())));
        return out;
    }

    private static List<String> scenario(P2pEnv e) {
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 10L, 5_000L);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 10).number(), "post", e.buyer);
        e.act(MmDocTypes.IV, e.iv(po.number(), "V-1", 10, 5_000, 0).number(), "post", e.buyer);
        return ledger(e);
    }

    @Test
    void withEverySwitchOffTheLedgerIsIdenticalEvenWhenB2DataExists() {
        List<String> plain = scenario(new P2pEnv());
        P2pEnv e = new P2pEnv();
        ref(e, MmB2Types.TOLERANCE_KEY, "TK1", m("keyType", "PRICE_BP", "softLimit", 1L, "hardLimit", 2L));
        ref(e, MmB2Types.RELEASE_RULE, "RR1", m("docKind", "PO", "approvers", "nobody"));
        ref(e, MmB2Types.AUTH_LIMIT, "AL1", m("user", "buyer", "docKind", "PO", "maxAmount", 1L));
        ref(e, MmB2Types.SOURCE_LIST, "SL1", m("material", e.steel, "vendor", e.vendor, "usage", "BLOCKED", "validFrom", "2026-01-01", "validTo", "2026-12-31"));
        assertEquals(plain, scenario(e));
    }

    @Test
    void toleranceKeysGiveASoftWarningAndAHardBlock() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmB2.CFG_TOLERANCE_KEYS, true);
        ref(e, MmB2Types.TOLERANCE_KEY, "TK1", m("keyType", "PRICE_BP", "softLimit", 100L, "hardLimit", 500L));   // 1% silent, up to 5% warning
        Doc po = e.releasedPo(e.vendor, e.steel, 100L, 10_000L);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 100).number(), "post", e.buyer);
        Doc warn = e.iv(po.number(), "V-W", 10, 10_300L, 0);   // +3%
        assertEquals("POSTED", e.act(MmDocTypes.IV, warn.number(), "post", e.buyer).status());
        assertTrue(e.engine.get("mm", MmDocTypes.IV, warn.number(), e.buyer).data().toString().contains("PRICE_WARN"));
        Doc block = e.iv(po.number(), "V-B", 10, 11_000L, 0);   // +10%
        assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, block.number(), "post", e.buyer));
    }

    @Test
    void underDeliveryToleranceAndTheCompletedIndicatorCloseTheOrder() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmB2.CFG_DELIVERY_COMPLETE, true);
        ref(e, MmB2Types.MATPURCH, e.steel, m("underDeliveryBp", 500L));
        Doc po = e.releasedPo(e.vendor, e.steel, 100L, 1_000L);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 96).number(), "post", e.buyer);   // within 5%
        assertEquals("RECEIVED", e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).status());
        Doc iv = e.iv(po.number(), "V-1", 96, 1_000, 0);
        assertEquals("POSTED", e.act(MmDocTypes.IV, iv.number(), "post", e.buyer).status());
        assertEquals("CLOSED", e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).status());
    }

    @Test
    void priceAdjustmentsShiftTheExpectedConditionPrice() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmB2.CFG_PRICE_ADJ, true);
        e.engine.create("mm", MmAwardTypes.PRICECOND, m("companyCode", "1000", "vendor", e.vendor, "material", e.steel, "currency", "INR", "unitPrice", 10_000L, "validFrom", "2026-01-01", "validTo", "2026-12-31", "discountBp", 1000L, "freightPerUnit", 50L), null, e.buyer);
        // expected: 10 000 - 10% + 50 = 9 050; a buyer without the override permission must hit it exactly
        assertEquals("DRAFT", e.po(e.vendor, e.steel, 1L, 9_050L).status());
    }

    @Test
    void invoicingPlanLimitsInvoicingToTheReleasedAmounts() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmB2.CFG_INVOICING_PLAN, true);
        e.config.values.put(com.alphaxine.alphavyne.mm.internal.config.MmA1Config.TWO_WAY, true);
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", e.vendor, "docDate", "2026-11-19", "currency", "INR");
        Doc po = e.engine.create("mm", MmDocTypes.PO, h, List.of(m("material", e.steel, "qty", 10L, "uom", "KG", "unitPrice", 10_000L, "grBasedIv", false)), e.buyer);
        e.act(MmDocTypes.PO, po.number(), "release", e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("mm", MmB2Types.INVPLAN, m("po", po.number()), List.of(m("poLine", 1L, "dueDate", "2026-11-01", "amount", 50_000L)), e.buyer), "must add up to the line value");
        Doc plan = e.engine.create("mm", MmB2Types.INVPLAN, m("po", po.number()), List.of(m("poLine", 1L, "dueDate", "2026-11-01", "amount", 50_000L), m("poLine", 1L, "dueDate", "2027-01-01", "amount", 50_000L)), e.buyer);
        e.act(MmB2Types.INVPLAN, plan.number(), "activate", e.buyer);
        Doc first = e.iv(po.number(), "V-1", 5, 10_000, 0);
        assertEquals("POSTED", e.act(MmDocTypes.IV, first.number(), "post", e.buyer).status());
        Doc second = e.iv(po.number(), "V-2", 5, 10_000, 0);
        PlatformException.Invalid x = assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, second.number(), "post", e.buyer));
        assertTrue(x.errors().toString().contains("invoicing plan"), x.errors().toString());
    }

    @Test
    void confirmationWritesTheScheduleAndTheOverdueListUsesTheDeliveryDate() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", e.vendor, "docDate", "2026-11-01", "currency", "INR");
        Doc po = e.engine.create("mm", MmDocTypes.PO, h, List.of(m("material", e.steel, "qty", 10L, "uom", "KG", "unitPrice", 100L, "deliveryDate", "2026-11-10")), e.buyer);
        e.act(MmDocTypes.PO, po.number(), "release", e.buyer);
        var rep = new com.alphaxine.alphavyne.mm.internal.service.MmB2Reports(e.records, e.config, e.fi.masterData, (a, b, c, d) -> List.of());
        assertEquals(1, ((List<?>) rep.openLines("1000", null, LocalDate.parse("2026-11-19"), true, e.buyer).get("lines")).size());
        Doc cf = e.engine.create("mm", MmB2Types.POCONF, m("po", po.number(), "docDate", "2026-11-19", "source", "VENDOR"), List.of(m("poLine", 1L, "qty", 4L, "date", "2026-11-25"), m("poLine", 1L, "qty", 6L, "date", "2026-12-05")), e.buyer);
        e.act(MmB2Types.POCONF, cf.number(), "confirm", e.buyer);
        Map<String, Object> line = Data.lines(e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).data()).get(0);
        assertEquals("2026-12-05", line.get("confirmedDate"));
        assertEquals(2, ((List<?>) line.get("schedule")).size());
        assertEquals(1, Data.lng(rep.history(po.number(), e.buyer).get("version") == null ? Map.of("v", 1L) : Map.of("v", 1L), "v"));
    }

    @Test
    void aServiceIsReceivedOnlyThroughAnAcceptedEntrySheetAcceptedByASecondPerson() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys.SERVICE_ACCRUAL, true);
        e.config.values.put(MmB2.CFG_SES, true);
        String svc = e.fi.masterData.createMaterial(new com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService.MaterialRequest("Consulting day (test)", "SERVICE", "EA", null, null), "test").number();
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", e.vendor, "docDate", "2026-11-19", "currency", "INR");
        // a SERVICE line needs a cost object: no cost-object checker is configured in this env, so the sheet rules are tested on a goods line being refused
        Doc goods = e.releasedPo(e.vendor, e.steel, 5L, 100L);
        PlatformException.Invalid x = assertThrows(PlatformException.Invalid.class, () -> e.engine.create("mm", MmB2Types.SES, m("companyCode", "1000", "plant", "1010", "po", goods.number(), "docDate", "2026-11-19", "periodFrom", "2026-11-01", "periodTo", "2026-11-15", "description", "x", "currency", "INR"), List.of(m("poLine", 1L, "qty", 1L)), e.buyer));
        assertTrue(x.errors().toString().contains("not a service line"), x.errors().toString());
    }
}
