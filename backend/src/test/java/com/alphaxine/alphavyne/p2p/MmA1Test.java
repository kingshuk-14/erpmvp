package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmA1Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmA1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 Materials over the real services (in-memory stores): PO change after release (MM-031) and 2-way match (MM-080). */
class MmA1Test {
    static final String GRIR = "230600", AP = "220100";

    private static Doc change(P2pEnv e, String po, Map<String, Object> line) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("po", po); h.put("reason", "Scope change (test)");
        line.put("lineNo", 1L);
        return e.engine.create("mm", MmA1Types.POCHANGE, h, List.of(line), e.buyer);
    }

    @Test
    void releasedOrderIsChangedThroughAVersionedDocumentWithReapprovalOnValueChange() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 100L, 5_000L);
        assertThrows(PlatformException.Invalid.class, () -> change(e, po.number(), new LinkedHashMap<>(Map.of("qty", 120L))), "switched off");
        e.config.values.put(MmA1Config.AMEND_ENABLED, true);
        e.chain("mm.POCHANGE", "mm.pochange.apply");
        Doc c1 = change(e, po.number(), new LinkedHashMap<>(Map.of("qty", 120L)));
        assertEquals(100_000L, Data.lng(c1.data(), "valueDelta"));
        assertEquals("IN_APPROVAL", e.act(MmA1Types.POCHANGE, c1.number(), "apply", e.buyer).status(), "the value moves: re-approval");
        assertEquals(500_000L, e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).amount(), "not changed before approval");
        assertEquals("APPLIED", e.approve("mm", MmA1Types.POCHANGE, c1.number()).status());
        Doc after = e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer);
        assertEquals(600_000L, after.amount());
        assertEquals("RELEASED", after.status());
        assertEquals(1L, Data.lng(after.data(), "poVersion"));
        assertEquals(1, ((List<?>) after.data().get("changeLog")).size());
        assertEquals(120_000L, Data.lng(Data.lines(after.data()).get(0), "qtyMilli"));

        // receive 60: the quantity cannot go below it; a date-only change needs no approval
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 60).number(), "post", e.buyer);
        PlatformException.Invalid low = assertThrows(PlatformException.Invalid.class, () -> change(e, po.number(), new LinkedHashMap<>(Map.of("qty", 50L))));
        assertTrue(low.getMessage().contains("already received"), low.getMessage());
        Doc dateOnly = change(e, po.number(), new LinkedHashMap<>(Map.of("deliveryDate", "2026-12-15")));
        assertEquals("APPLIED", e.act(MmA1Types.POCHANGE, dateOnly.number(), "apply", e.buyer).status(), "no value change: applied at once");
        assertEquals(2L, Data.lng(e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).data(), "poVersion"));
        // after an invoice the price is fixed
        e.act(MmDocTypes.IV, e.iv(po.number(), "V-1", 60, 5_000, 0).number(), "post", e.buyer);
        PlatformException.Invalid priced = assertThrows(PlatformException.Invalid.class, () -> change(e, po.number(), new LinkedHashMap<>(Map.of("unitPrice", 6_000L))));
        assertTrue(priced.getMessage().contains("already invoiced"), priced.getMessage());
        // an order that is no longer open cannot be changed
        Doc draft = e.po(e.vendor, e.steel, 10L, 100L);
        assertThrows(PlatformException.Invalid.class, () -> change(e, draft.number(), new LinkedHashMap<>(Map.of("qty", 11L))));
    }

    @Test
    void twoWayMatchLetsAServiceLineBeInvoicedBeforeReceiptOnlyWhenSwitchedOn() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", e.vendor); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", e.steel); l.put("qty", 10L); l.put("uom", "KG"); l.put("unitPrice", 5_000L); l.put("grBasedIv", false);
        Doc po = e.engine.create("mm", MmDocTypes.PO, h, List.of(l), e.buyer);
        e.act(MmDocTypes.PO, po.number(), "release", e.buyer);
        Doc iv = e.iv(po.number(), "V-1", 10, 5_000, 0);
        assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, iv.number(), "post", e.buyer), "flag off: a receipt is needed");
        assertEquals(0, e.balance(AP));
        e.config.values.put(MmA1Config.TWO_WAY, true);
        assertEquals("POSTED", e.act(MmDocTypes.IV, iv.number(), "post", e.buyer).status());
        assertEquals(50_000, e.balance(GRIR), "GR/IR is debited until the receipt arrives");
        Doc over = e.iv(po.number(), "V-2", 1, 5_000, 0);
        assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, over.number(), "post", e.buyer), "never more than ordered");
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 10).number(), "post", e.buyer);
        assertEquals(0, e.balance(GRIR), "the receipt clears it");
    }

    @Test
    void changeNoticeAndOutputRulesForPurchaseDocuments() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys().keys()) e.config.values.putIfAbsent(k.key(), k.defaultValue());
        e.config.values.put(MmA1Config.AMEND_ENABLED, true);
        var pdf = new com.alphaxine.alphavyne.mm.internal.service.PoPdfService(e.records, e.fi.masterData, e.config, e.fi.audit, e.fi.clock, List.of());
        Doc po = e.releasedPo(e.vendor, e.steel, 100L, 5_000L);
        Doc c = change(e, po.number(), new LinkedHashMap<>(Map.of("unitPrice", 6_000L)));
        assertThrows(PlatformException.Invalid.class, () -> pdf.changeNotice(c, po), "not applied yet");
        Doc applied = e.act(MmA1Types.POCHANGE, c.number(), "apply", e.buyer);
        Doc cur = e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> pdf.changeNotice(applied, cur), "the order PDF is switched off");
        e.config.values.put(com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys.ENABLED, true);
        String text = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.changeNotice(applied, cur));
        assertTrue(text.contains("change notice") && text.contains(po.number()) && text.contains("50.00") && text.contains("60.00"), text);
        // output rules: required, none exists -> refused; a rule for the vendor allows it
        e.config.values.put(MmA1Config.OUTPUT_RULES, true);
        assertThrows(PlatformException.Invalid.class, () -> pdf.changeNotice(applied, cur));
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(cur));
        e.refs.create("mm", MmA1Types.OUTPUT_RULE, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("CHG", true, Map.of("docKind", "POCHANGE", "medium", "PRINT")), e.finance);
        assertTrue(com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.changeNotice(applied, cur)).contains("change notice"));
    }
}
