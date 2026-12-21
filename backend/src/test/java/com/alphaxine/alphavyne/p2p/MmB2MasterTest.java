package com.alphaxine.alphavyne.p2p;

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
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 Purchasing master data and order controls over the real services (in-memory stores). Clock 2026-11-19. */
class MmB2MasterTest {
    static void ref(P2pEnv e, String kind, String code, Map<String, Object> f) { e.refs.create("mm", kind, new ReferenceService.Change(code, true, f), e.finance); }

    static Map<String, Object> m(Object... kv) { return Data.mapOf(kv); }

    @Test
    void switchesOffChangeNothingAndOnTheOrderControlsApply() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        ref(e, MmB2Types.PURCH_GROUP, "PG1", m("name", "IT buying", "plants", "1010"));
        // off: an order without purchasing group is fine
        assertTrue(e.po(e.vendor, e.steel, 10L, 100L).number().startsWith("PO"));
        e.config.values.put(MmB2.CFG_PURCH_GROUP_REQUIRED, true);
        assertThrows(PlatformException.Invalid.class, () -> e.po(e.vendor, e.steel, 10L, 100L), "group required");
        // vendor purchasing block and minimum order value
        e.config.values.put(MmB2.CFG_VENDOR_DATA, true);
        Doc vp = e.engine.create("mm", MmAwardTypes.VENDORPURCH, m("vendor", e.vendor, "companyCode", "1000", "minOrderValue", 50_000L), null, e.buyer);
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", e.vendor, "docDate", "2026-11-19", "currency", "INR", "purchasingGroup", "PG1");
        PlatformException.Invalid low = assertThrows(PlatformException.Invalid.class, () -> e.engine.create("mm", MmDocTypes.PO, h, List.of(m("material", e.steel, "qty", 1L, "uom", "KG", "unitPrice", 100L)), e.buyer));
        assertTrue(low.errors().get(0).contains("minimum order value"), low.errors().toString());
        assertEquals("DRAFT", e.engine.create("mm", MmDocTypes.PO, h, List.of(m("material", e.steel, "qty", 10L, "uom", "KG", "unitPrice", 10_000L)), e.buyer).status());
        e.engine.update("mm", MmAwardTypes.VENDORPURCH, vp.number(), m("vendor", e.vendor, "companyCode", "1000", "purchasingBlock", true, "blockReason", "audit"), null, null, e.buyer);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.create("mm", MmDocTypes.PO, h, List.of(m("material", e.steel, "qty", 10L, "uom", "KG", "unitPrice", 10_000L)), e.buyer)).errors().get(0).contains("purchasing block"));
    }

    @Test
    void sourceListBlocksFixesAndDeterminesTheVendorAndTheBatchConversionGroupsByVendor() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmB2.CFG_SOURCE_LIST, true);
        ref(e, MmB2Types.SOURCE_LIST, "SL1", m("material", e.steel, "vendor", e.vendor, "usage", "BLOCKED", "validFrom", "2026-01-01", "validTo", "2026-12-31"));
        ref(e, MmB2Types.SOURCE_LIST, "SL2", m("material", e.steel, "vendor", e.vendor2, "usage", "FIXED", "validFrom", "2026-01-01", "validTo", "2026-12-31"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.po(e.vendor, e.steel, 1L, 100L)).errors().get(0).contains("blocked"));
        assertEquals("DRAFT", e.po(e.vendor2, e.steel, 1L, 100L).status());
        // two approved requisitions are converted into ONE order of the fixed vendor, priced from the requisition estimate
        List<String> prs = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Doc pr = e.engine.create("mm", MmDocTypes.PR, m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", e.steel, "qty", 5L, "uom", "KG", "estimatedPrice", 100L)), e.buyer);
            e.act(MmDocTypes.PR, pr.number(), "approve", e.buyer);
            prs.add(pr.number());
        }
        Map<String, Object> r = e.b2flows.convertApproved("1010", e.buyer);
        assertEquals(1, ((List<?>) r.get("orders")).size());
        assertEquals(2, ((List<?>) r.get("converted")).size());
        String po = (String) ((Map<?, ?>) ((List<?>) r.get("orders")).get(0)).get("order");
        assertEquals(e.vendor2, Data.str(e.engine.get("mm", MmDocTypes.PO, po, e.buyer).data(), "vendor"));
        assertEquals("CONVERTED", e.engine.get("mm", MmDocTypes.PR, prs.get(0), e.buyer).status());
    }

    @Test
    void releaseRulesAndAuthorisationLimitsDecideWhoMayRelease() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.po(e.vendor, e.steel, 10L, 100_000L);   // 1 000 000
        e.config.values.put(MmB2.CFG_RELEASE_RULES, true);
        ref(e, MmB2Types.RELEASE_RULE, "RR1", m("docKind", "PO", "minAmount", 500_000L, "approvers", "head.of.it"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.PO, po.number(), "release", e.buyer)).errors().get(0).contains("RR1"));
        ref(e, MmB2Types.RELEASE_RULE, "RR0", m("docKind", "PO", "maxAmount", 10L, "approvers", "nobody"));   // does not match the value
        e.config.values.put(MmB2.CFG_RELEASE_RULES, false);
        e.config.values.put(MmB2.CFG_AUTH_LIMITS, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.PO, po.number(), "release", e.buyer)).errors().get(0).contains("no authorisation limit"));
        ref(e, MmB2Types.AUTH_LIMIT, "AL1", m("user", "buyer", "docKind", "PO", "maxAmount", 500_000L));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.PO, po.number(), "release", e.buyer)).errors().get(0).contains("above the authorisation limit"));
        ref(e, MmB2Types.AUTH_LIMIT, "AL2", m("user", "buyer", "docKind", "PO", "maxAmount", 2_000_000L));
        assertEquals("RELEASED", e.act(MmDocTypes.PO, po.number(), "release", e.buyer).status());
    }
}
