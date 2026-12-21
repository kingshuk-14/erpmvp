package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW1;
import com.alphaxine.alphavyne.src.api.SrcW3;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W3 Sourcing over the real hooks (in-memory stores): bid revision and alternatives, the exact optimiser, task dependencies and supplier change requests. */
class SrcW3Test {
    static final class Fix {
        final CommercialW3Env e = CommercialW3Env.inMemory();
        final String steel = e.material("Steel", "KG"), copper = e.material("Copper", "KG");
        Doc rfq;

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc publishedEvent(String... vendors) {
            rfq = e.engine.create("src", SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Metals", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"),
                    List.of(m("material", steel, "qty", 100, "uom", "KG"), m("material", copper, "qty", 100, "uom", "KG")), e.user);
            for (String v : vendors) e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v), e.user);
            e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.user);
            return rfq;
        }

        Doc bid(String vendor, Map<String, Object> extra, long... prices) {
            Map<String, Object> h = m("rfq", rfq.number(), "companyCode", "1000", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 14);
            h.putAll(extra);
            List<Map<String, Object>> lines = new java.util.ArrayList<>();
            for (int i = 0; i < prices.length; i++) if (prices[i] > 0) lines.add(m("rfqLine", (long) (i + 1), "unitPrice", prices[i]));
            return e.engine.create("src", SrcDocTypes.BID, h, lines, e.user);
        }

        Doc submit(Doc b) { return e.act("src", SrcDocTypes.BID, b.number(), "submit", e.user); }

        void close() {
            cfg("src.score.weight_price_bp", 10_000L); e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.user); }
    }

    @Test void aRevisionReplacesTheEarlierBidAndAnAlternativeStandsBesideIt() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        f.publishedEvent(v);
        Doc first = f.submit(f.bid(v, Map.of(), 1_000, 2_000));
        assertThrows(PlatformException.Invalid.class, () -> f.bid(v, Map.of(), 900, 1_900), "a second bid is refused as before");
        assertThrows(PlatformException.Invalid.class, () -> f.bid(v, Map.of("revisionOf", first.number()), 900, 1_900), "off");
        f.cfg(SrcW3.CFG_REVISIONS, true);
        Doc rev = f.submit(f.bid(v, Map.of("revisionOf", first.number()), 900, 1_900));
        assertEquals("WITHDRAWN", f.e.engine.get("src", SrcDocTypes.BID, first.number(), f.e.user).status());
        assertEquals(first.number(), Data.str(f.e.engine.get("src", SrcDocTypes.BID, first.number(), f.e.user).data(), "supersededBy") == null ? "" : first.number());
        assertEquals(2L, Data.lng(rev.data(), "revision"));
        // alternatives
        assertThrows(PlatformException.Invalid.class, () -> f.bid(v, Map.of("alternativeOf", rev.number(), "alternativeLabel", "ready-made"), 800, 1_800), "off");
        f.cfg(SrcW3.CFG_ALTERNATIVES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.bid(v, Map.of("alternativeOf", rev.number()), 800, 1_800), "label needed");
        Doc alt = f.submit(f.bid(v, Map.of("alternativeOf", rev.number(), "alternativeLabel", "ready-made, 6 weeks"), 800, 1_800));
        Map<String, Object> h = f.e.srcW3.bidHistory(f.rfq.number(), v);
        assertEquals(3, ((List<?>) h.get("bids")).size());
        assertTrue(f.e.engine.get("src", SrcDocTypes.BID, alt.number(), f.e.user).status().equals("SUBMITTED"));
        // another supplier's bid cannot be revised
        String w = f.e.partner("VENDOR");
        assertThrows(PlatformException.Invalid.class, () -> f.bid(w, Map.of("revisionOf", rev.number()), 1, 1));
    }

    @Test void theExactOptimiserBeatsTheGreedyProposalWhenTheSupplierLimitBinds() {
        Fix f = new Fix();
        String a = f.e.partner("VENDOR"), b = f.e.partner("VENDOR"), c = f.e.partner("VENDOR");
        f.publishedEvent(a, b, c);
        // line 1 (100 kg): A 10, B 11, C 30. line 2 (100 kg): A 40, B 12, C 11.  One supplier at most: B total 1,100+1,200 = 2,300; A 1,000+4,000; C 3,000+1,100.  Two suppliers: A for line 1 and C for line 2 = 2,100.
        f.submit(f.bid(a, Map.of(), 10, 40));
        f.submit(f.bid(b, Map.of(), 11, 12));
        f.submit(f.bid(c, Map.of(), 30, 11));
        f.close();
        Map<String, Object> one = f.e.srcW3.optimiseExact(f.rfq.number(), 10_000, 1);
        assertEquals(List.of(b), one.get("suppliers"));
        assertEquals(2_300L, one.get("totalValue"), "100 kg at 11 and 12, in minor units");
        Map<String, Object> two = f.e.srcW3.optimiseExact(f.rfq.number(), 10_000, 2);
        assertEquals(2_100L, two.get("totalValue"));
        assertEquals(2, ((List<?>) two.get("suppliers")).size());
        Map<String, Object> capped = f.e.srcW3.optimiseExact(f.rfq.number(), 6_000, 0);   // nobody may take more than 60 percent of a line
        assertEquals(0, ((List<?>) capped.get("unallocated")).size());
        Map<String, Object> tight = f.e.srcW3.optimiseExact(f.rfq.number(), 6_000, 1);    // one supplier at 60 percent leaves 40 percent unallocated
        assertEquals(2, ((List<?>) tight.get("unallocated")).size());
    }

    @Test void aTaskWaitsForItsPredecessorsAndACircleIsRefused() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        f.publishedEvent(v);
        Doc t1 = f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "Write the specification"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "Review", "dependsOn", t1.number()), null), "off");
        f.cfg(SrcW3.CFG_TASK_DEPS, true);
        Doc t2 = f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "Review", "dependsOn", t1.number()), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("src", SrcW1.TASK, t2.number(), "done", f.e.user));
        f.e.act("src", SrcW1.TASK, t1.number(), "done", f.e.user);
        assertEquals("DONE", f.e.act("src", SrcW1.TASK, t2.number(), "done", f.e.user).status());
        Doc a = f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "A"), null);
        Doc b = f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "B", "dependsOn", a.number()), null);
        Doc c = f.e.create("src", SrcW1.TASK, m("rfq", f.rfq.number(), "title", "C", "dependsOn", b.number()), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("src", SrcW1.TASK, a.number(), m("rfq", f.rfq.number(), "title", "A", "dependsOn", c.number()), null, a.version(), f.e.user), "a -> c -> b -> a is a circle");
    }

    @Test void aSupplierChangeNeedsASecondPersonAndABankChangeNeedsACallback() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        Map<String, Object> h = m("vendor", v, "changeKind", "BANK", "fieldName", "Account number", "proposedValue", "123456789", "currentValue", "987654321");
        assertThrows(PlatformException.class, () -> f.e.create("src", SrcW3.SUPPLIER_CHANGE, h, null), "off");
        f.cfg(SrcW3.CFG_CHANGES, true);
        f.cfg(SrcW3.CFG_BANK_CALLBACK, true);
        Doc d = f.e.create("src", SrcW3.SUPPLIER_CHANGE, h, null);
        f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "submit", f.e.user);
        var second = f.e.other("second", "src.supplier_change.approve", "src.supplier_change.verify", "src.supplier_change.read");
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", f.e.user), "the requester cannot approve");
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", second), "no call-back yet");
        f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "callback", second);
        assertEquals("APPROVED", f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", second).status());
    }

    @Test void aTechnicalReaderSeesBidsWithoutPricesBeforeTheCommercialOpening() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        f.cfg("src.b2.sealed_bids", true);
        f.cfg("src.b2.opening_quorum", 1L);
        f.cfg("src.score.weight_price_bp", 10_000L);
        f.rfq = f.e.engine.create("src", SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Metals", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-11-19", "sealed", true, "twoEnvelope", true), List.of(m("material", f.steel, "qty", 100, "uom", "KG")), f.e.user);
        f.e.engine.transition("src", SrcDocTypes.RFQ, f.rfq.number(), "invite", Map.of("vendor", v), f.e.user);
        f.e.engine.transition("src", SrcDocTypes.RFQ, f.rfq.number(), "publish", Map.of(), f.e.user);
        Doc bid = f.submit(f.bid(v, Map.of(), 1_000));
        f.e.engine.transition("src", SrcDocTypes.RFQ, f.rfq.number(), "close", Map.of(), f.e.user);
        f.e.engine.transition("src", SrcDocTypes.RFQ, f.rfq.number(), "open_bids", Map.of("envelope", "TECHNICAL"), f.e.user);
        var reader = f.e.other("reader", "src.bid.read", "src.rfq.technical_view");
        assertThrows(PlatformException.class, () -> f.e.engine.get("src", SrcDocTypes.BID, bid.number(), reader), "hidden until the commercial opening, as before");
        f.cfg(SrcW3.CFG_TECH_MASK, true);
        Doc seen = f.e.engine.get("src", SrcDocTypes.BID, bid.number(), reader);
        assertEquals(0L, seen.amount());
        assertEquals("***", String.valueOf(Data.lines(seen.data()).get(0).get("unitPrice")));
        assertEquals("***", String.valueOf(seen.data().get("total")));
        var other = f.e.other("other", "src.bid.read");
        assertThrows(PlatformException.class, () -> f.e.engine.get("src", SrcDocTypes.BID, bid.number(), other), "without the technical view permission it stays hidden");
    }

    @Test void anApprovedContactChangeIsAppliedToTheMasterDataOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        f.cfg(SrcW3.CFG_CHANGES, true);
        var second = f.e.other("second", "src.supplier_change.approve", "src.supplier_change.read");
        Doc d = f.e.create("src", SrcW3.SUPPLIER_CHANGE, m("vendor", v, "changeKind", "CONTACT", "fieldName", "email", "proposedValue", "new@supplier.test"), null);
        f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "submit", f.e.user);
        Doc a = f.e.act("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", second);
        assertTrue(!Data.bool(a.data(), "applied"));
        Doc d2 = f.e.create("src", SrcW3.SUPPLIER_CHANGE, m("vendor", v, "changeKind", "CONTACT", "fieldName", "email", "proposedValue", "new@supplier.test"), null);
        f.e.act("src", SrcW3.SUPPLIER_CHANGE, d2.number(), "submit", f.e.user);
        f.cfg(SrcW3.CFG_CHANGE_APPLY, true);
        Doc b = f.e.act("src", SrcW3.SUPPLIER_CHANGE, d2.number(), "approve", second);
        assertTrue(Data.bool(b.data(), "applied"));
        assertEquals("new@supplier.test", f.e.p.md().partner(v).email());
        Doc d3 = f.e.create("src", SrcW3.SUPPLIER_CHANGE, m("vendor", v, "changeKind", "CONTACT", "fieldName", "address", "proposedValue", "x"), null);
        f.e.act("src", SrcW3.SUPPLIER_CHANGE, d3.number(), "submit", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("src", SrcW3.SUPPLIER_CHANGE, d3.number(), "approve", second), "only name, email and phone");
    }
}
