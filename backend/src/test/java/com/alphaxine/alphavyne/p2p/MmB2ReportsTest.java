package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.MmB2Reports;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 purchasing reports, the receipt draft from a shipping notice (SRC-045) and the value cap of a contract (SRC-037 / MM-037). Clock 2026-11-19. */
class MmB2ReportsTest {
    MmB2Reports reports(P2pEnv e) { return new MmB2Reports(e.records, e.config, e.fi.masterData, null); }

    @Test void aShippingNoticePrefillsTheReceiptAndCutsWhatIsNoLongerOpen() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 10L, 5_000L);
        e.srcKit.core().insert(SrcDocTypes.ASN, "SENT", null, e.vendor, null, 0, Data.mapOf("po", po.number(), "vendor", e.vendor, "shipDate", "2026-11-19", "expectedArrival", "2026-11-22", "trackingRef", "TRK-9",
                "lines", List.of(Data.mapOf("poLine", 1L, "qty", 12), Data.mapOf("poLine", 7L, "qty", 1))), "vendor.user");
        String asn = e.srcKit.core().all(SrcDocTypes.ASN).get(0).number();
        Map<String, Object> d = reports(e).receiptFromAsn(asn, e.buyer);
        @SuppressWarnings("unchecked") Map<String, Object> h = (Map<String, Object>) d.get("header");
        assertEquals(po.number(), h.get("po"));
        assertEquals("TRK-9", h.get("deliveryNote"));
        assertEquals(1, ((List<?>) d.get("lines")).size());
        assertEquals(2, ((List<?>) d.get("warnings")).size(), "one line cut to the open quantity, one line the order does not have");
        assertThrows(PlatformException.NotFound.class, () -> reports(e).receiptFromAsn("AS-NOPE", e.buyer));
    }

    @Test void openOrderSpendDuplicateAndStockReportsAnswer() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 10L, 5_000L);
        MmB2Reports r = reports(e);
        Map<String, Object> open = r.openLines("1000", null, LocalDate.parse("2026-11-19"), false, e.buyer);
        assertEquals(1, open.get("count"));
        assertEquals(50_000L, open.get("openValue"));
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 10).number(), "post", e.buyer);
        assertEquals(0, r.openLines("1000", null, LocalDate.parse("2026-11-19"), false, e.buyer).get("count"));
        assertTrue(r.spend("1000", "VENDOR", null, null, e.buyer).toString().contains("50000"));
        assertTrue(r.stockOn("1010", LocalDate.parse("2026-11-19"), e.buyer).toString().contains(e.steel));
        assertEquals(0, r.stockOn("1010", LocalDate.parse("2026-11-01"), e.buyer).toString().contains(e.steel) ? 1 : 0, "nothing was in stock before the receipt");
        assertThrows(PlatformException.Invalid.class, () -> r.stockOn("1010", null, e.buyer));
        assertTrue(r.duplicateVendors(e.buyer).containsKey("groups") || !r.duplicateVendors(e.buyer).isEmpty());
        assertTrue(r.history(po.number(), e.buyer).toString().contains(po.number()));
    }

    @Test void aContractValueCapRefusesAnOrderThatWouldExceedIt() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(SrcB2.CFG_CONTRACT, true);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "Cap"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-11-19");
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, h, List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG")), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        Map<String, Object> bh = new LinkedHashMap<>();
        bh.put("rfq", rfq.number()); bh.put("companyCode", "1000"); bh.put("vendor", e.vendor); bh.put("docDate", "2026-11-19"); bh.put("currency", "INR"); bh.put("validUntil", "2027-01-31"); bh.put("leadTimeDays", 10L);
        Doc b = e.engine.create("src", SrcDocTypes.BID, bh, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 5_000L)), e.buyer);
        e.engine.transition("src", SrcDocTypes.BID, b.number(), "submit", Map.of(), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.buyer);
        String contract = Data.str(e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b.number(), "contractValidTo", "2027-12-31"), e.buyer).data(), "contract");
        e.engine.transition("src", SrcDocTypes.CONTRACT, contract, "amend", Map.of("reason", "Budget", "newValueCap", 100_000L), e.buyer);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.flows.createOrderFromContract(new PurchasingFlows.PoFromContract(contract, "1010", List.of(Data.mapOf("material", e.steel, "qty", 40))), e.buyer));
        assertTrue(ex.getMessage().contains("value cap"), ex.getMessage());
        assertEquals("DRAFT", e.flows.createOrderFromContract(new PurchasingFlows.PoFromContract(contract, "1010", List.of(Data.mapOf("material", e.steel, "qty", 10))), e.buyer).status());
        assertThrows(PlatformException.Invalid.class, () -> e.flows.createOrderFromContract(new PurchasingFlows.PoFromContract(contract, "1010", List.of(Data.mapOf("material", e.steel, "qty", 11))), e.buyer), "50000 + 55000 is over the cap of 100000");
    }
}
