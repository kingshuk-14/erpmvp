package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SourcingTest {
    Doc rfq(P2pEnv e) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "Steel sheet Q1"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-12-01");
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", e.steel); l.put("qty", 100); l.put("uom", "KG");
        return e.engine.create("src", SrcDocTypes.RFQ, h, List.of(l), e.buyer);
    }

    Doc bid(P2pEnv e, String rfq, String vendor, long price, long lead) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("rfq", rfq); h.put("companyCode", "1000"); h.put("vendor", vendor); h.put("docDate", "2026-11-20"); h.put("currency", "INR"); h.put("validUntil", "2027-01-31"); h.put("leadTimeDays", lead);
        return e.engine.create("src", SrcDocTypes.BID, h, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", price)), e.buyer);
    }

    Doc act(P2pEnv e, String kind, String no, String action, Map<String, Object> params) { return e.engine.transition("src", kind, no, action, params, e.buyer); }

    @Test void supplierRegistrationCreatesTheVendorOnlyWhenSomeoneElseApproves() {
        P2pEnv e = new P2pEnv();
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("legalName", "Shakti Steels Pvt Ltd (test)"); h.put("country", "IN"); h.put("taxId", "TAX-123"); h.put("contactName", "R. Rao"); h.put("contactEmail", "rao@example.test");
        Doc reg = e.engine.create("src", SrcDocTypes.SUPPLIER_REG, h, null, e.buyer);
        assertEquals("SUBMITTED", reg.status());
        e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "review", Map.of(), e.buyer);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.buyer));
        assertTrue(ex.getMessage().contains("cannot be approved by the person who entered it"), ex.getMessage());
        Doc ok = e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver);
        assertEquals("APPROVED", ok.status());
        String vendor = Data.str(ok.data(), "partnerNumber");
        assertTrue(e.fi.masterData.businessPartnerHasRole(vendor, "VENDOR"), "approval created the vendor " + vendor);
    }

    @Test void rfqToComparisonToAwardToContractToOrderAtTheContractPrice() {
        P2pEnv e = new P2pEnv();
        Doc rfq = rfq(e);
        act(e, SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor));
        act(e, SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor2));
        act(e, SrcDocTypes.RFQ, rfq.number(), "publish", Map.of());
        Doc b1 = bid(e, rfq.number(), e.vendor, 5_000, 10);
        Doc b2 = bid(e, rfq.number(), e.vendor2, 4_800, 30);
        act(e, SrcDocTypes.BID, b1.number(), "submit", Map.of());
        act(e, SrcDocTypes.BID, b2.number(), "submit", Map.of());
        // a vendor that was not invited cannot bid
        String stranger = e.fi.partner("VENDOR");
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.BID, bid(e, rfq.number(), stranger, 1, 1).number(), "submit", Map.of()));
        act(e, SrcDocTypes.BID, b1.number(), "score", Map.of("technicalScore", 90));
        act(e, SrcDocTypes.BID, b2.number(), "score", Map.of("technicalScore", 60));
        act(e, SrcDocTypes.RFQ, rfq.number(), "close", Map.of());
        SourcingService.Comparison c = e.sourcing.compare(rfq.number());
        assertEquals(2, c.bids().size());
        SourcingService.BidRow first = c.bids().stream().filter(b -> b.rank() != null && b.rank() == 1).findFirst().orElseThrow();
        // price score 6000: b2 cheapest = 10000bp -> 6000; b1 4800/5000 = 9600bp -> 5760. technical 3000: 90 -> 2700 (b1), 60 -> 1800. delivery 1000: b1 10 days best -> 1000, b2 10/30 -> 333
        assertEquals(e.vendor, first.vendor(), "technical and delivery outweigh the price gap: " + c.bids());
        assertEquals(c.recommendedBid(), first.bid());
        // awarding the lower-ranked bid without a justification is refused
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b2.number(), "contractValidTo", "2027-12-31")));
        assertTrue(ex.getMessage().toLowerCase().contains("justif"), ex.getMessage());
        Doc awarded = act(e, SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b1.number(), "contractValidTo", "2027-12-31"));
        assertEquals("AWARDED", awarded.status());
        assertEquals("AWARDED", e.engine.get("src", SrcDocTypes.BID, b1.number(), e.buyer).status());
        assertEquals("REJECTED", e.engine.get("src", SrcDocTypes.BID, b2.number(), e.buyer).status());
        String contract = Data.str(awarded.data(), "contract");
        assertEquals("ACTIVE", e.engine.get("src", SrcDocTypes.CONTRACT, contract, e.buyer).status());
        // order from the contract takes the awarded price; a different price on a contract line is refused
        Doc po = e.flows.createOrderFromContract(new PurchasingFlows.PoFromContract(contract, "1010", List.of(Data.mapOf("material", e.steel, "qty", 40))), e.buyer);
        assertEquals(200_000, po.amount());
        Doc line = e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer);
        Map<String, Object> bad = new LinkedHashMap<>(Data.lines(line.data()).get(0));
        bad.put("unitPrice", 6_000L);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.update("mm", MmDocTypes.PO, po.number(), line.data(), List.of(bad), null, e.buyer));
    }
}
