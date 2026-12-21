package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W3 Materials over the real hooks (in-memory stores and a test event mapping): number ranges, outline agreements, catalogue movements, revaluation and landed cost. */
class MmW3Test {
    static final class Fix {
        final CommercialW3Env e = CommercialW3Env.inMemory();
        final String vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", goods, "qty", 100L, "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("mm", kind, new Change(code, true, data), e.user); }

        Doc po(Map<String, Object> extra, long qty, long price) {
            Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR");
            h.putAll(extra);
            return e.create("mm", MmDocTypes.PO, h, List.of(m("material", goods, "qty", qty, "uom", "EA", "unitPrice", price)));
        }

        Doc catMove(String type, long qty, Map<String, Object> extra) {
            Map<String, Object> h = m("companyCode", "1000", "movementType", type, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "currency", "INR");
            h.putAll(extra);
            return e.create("mm", MmW3.CAT_MOVE, h, List.of(m("material", goods, "qty", qty)));
        }

        long ledger() { return e.ledgerNet.getAsLong(); }
    }

    // ---- MM-022 --------------------------------------------------------------------------------------------------------------------------------

    @Test void numbersComeFromTheRangeOfTheCompanyAndYearAndAMissingRangeIsRefused() {
        Fix f = new Fix();
        String before = f.po(Map.of(), 1, 100).number();
        f.cfg(MmW3.CFG_NUMBERS, true);
        f.cfg(MmW3.CFG_NUMBER_KINDS, "PO");
        assertThrows(PlatformException.class, () -> f.po(Map.of(), 1, 100), "no range: refused, never numbered from another range");
        f.e.p.numbering().ensureRange("MMR_PO", "1000", 2026, "4500", 6, "Orders 1000 2026");
        Doc po = f.po(Map.of(), 1, 100);
        assertTrue(po.number().startsWith("4500"), po.number());
        assertTrue(!po.number().equals(before));
        // a kind that is not listed keeps its own range
        Doc pr = f.e.create("mm", MmDocTypes.PR, m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        assertTrue(!pr.number().startsWith("4500"));
    }

    // ---- MM-037 --------------------------------------------------------------------------------------------------------------------------------

    @Test void aValueAgreementLimitsTheCallOffs() {
        Fix f = new Fix();
        assertThrows(PlatformException.class, () -> f.e.create("mm", MmW3.OUTLINE, m("companyCode", "1000", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR", "agreementKind", "VALUE", "validFrom", "2026-11-01", "validTo", "2027-03-31", "targetValue", 50_000L), null), "off");
        f.cfg(MmW3.CFG_OUTLINE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmW3.OUTLINE, m("companyCode", "1000", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR", "agreementKind", "VALUE", "validFrom", "2026-11-01", "validTo", "2027-03-31"), null), "no target");
        Doc oa = f.e.create("mm", MmW3.OUTLINE, m("companyCode", "1000", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR", "agreementKind", "VALUE", "validFrom", "2026-11-01", "validTo", "2027-03-31", "targetValue", 50_000L), null);
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("outlineAgreement", oa.number()), 10, 1_000), "not active yet");
        f.e.act("mm", MmW3.OUTLINE, oa.number(), "activate", f.e.user);
        f.po(Map.of("outlineAgreement", oa.number()), 30, 1_000);
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("outlineAgreement", oa.number()), 21, 1_000), "30,000 + 21,000 is over 50,000");
        f.po(Map.of("outlineAgreement", oa.number()), 20, 1_000);
        Map<String, Object> c = f.e.mmW3.consumption(oa.number());
        assertEquals(50_000L, c.get("used"));
        assertEquals(0L, c.get("remaining"));
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("outlineAgreement", oa.number(), "docDate", "2027-04-01"), 1, 1_000), "outside the validity");
    }

    @Test void aQuantityAgreementChecksMaterialQuantityAndAgreedPrice() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_OUTLINE, true);
        Doc oa = f.e.create("mm", MmW3.OUTLINE, m("companyCode", "1000", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR", "agreementKind", "QUANTITY", "validFrom", "2026-11-01", "validTo", "2027-03-31"), List.of(m("material", f.goods, "targetQty", 100L, "agreedPrice", 900L)));
        f.e.act("mm", MmW3.OUTLINE, oa.number(), "activate", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("outlineAgreement", oa.number()), 10, 1_000), "price differs from the agreed price");
        f.po(Map.of("outlineAgreement", oa.number()), 60, 900);
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("outlineAgreement", oa.number()), 41, 900), "60 + 41 over 100");
        f.po(Map.of("outlineAgreement", oa.number()), 40, 900);
    }

    // ---- MM-046/047/048/053/054/068 -------------------------------------------------------------------------------------------------------------

    @Test void aReturnToVendorIsRefusedBeforeStockMovesWhenFinanceHasNoMapping() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_CATMOVE, true);
        f.ref(MmW3.REASON_CODE, "DEFECT", Map.of("name", "Defective"));
        f.ref(MmW3.MOVEMENT_TYPE, "RTV", Map.of("name", "Return to vendor", "direction", "ISSUE", "businessEvent", "MM_RETURN_TO_VENDOR", "requireReason", true, "requirePartner", true));
        assertThrows(PlatformException.Invalid.class, () -> f.catMove("RTV", 5, Map.of()), "reason and vendor are required");
        Doc d = f.catMove("RTV", 5, Map.of("reason", "DEFECT", "partner", f.vendor));
        long stock = f.e.stock.onHand(f.goods, "1010", "0001"), ledger = f.ledger();
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.CAT_MOVE, d.number(), "post", f.e.user), "no template and no accounts for the event: nothing posted");
        assertEquals(stock, f.e.stock.onHand(f.goods, "1010", "0001"), "stock did not move");
        assertEquals(ledger, f.ledger());
        assertTrue(f.e.events.posted.isEmpty());
        f.e.events.mapped.add("MM_RETURN_TO_VENDOR");
        Doc posted = f.e.act("mm", MmW3.CAT_MOVE, d.number(), "post", f.e.user);
        assertEquals("POSTED", posted.status());
        assertEquals(stock - 5_000L, f.e.stock.onHand(f.goods, "1010", "0001"));
        assertEquals(5_000L, Data.lng(posted.data(), "postedValue"), "5 pieces at 10.00");
        var req = f.e.events.posted.get(0);
        assertEquals("MM_RETURN_TO_VENDOR", req.businessEvent());
        assertEquals("FG", req.items().get(0).dimensions().get("materialGroup"));
        assertNotNull(Data.str(posted.data(), "financeDocument"));
        Doc rev = f.e.engine.transition("mm", MmW3.CAT_MOVE, d.number(), "reverse", m("reason", "Wrong vendor"), f.e.user);
        assertEquals("REVERSED", rev.status());
        assertEquals(stock, f.e.stock.onHand(f.goods, "1010", "0001"));
        assertEquals(1, f.e.events.reversed.size());
    }

    @Test void aFreeReceiptAndATransferPostingWork() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_CATMOVE, true);
        f.ref(MmW3.MOVEMENT_TYPE, "FREE", Map.of("name", "Free receipt", "direction", "RECEIPT", "businessEvent", "MM_FREE_RECEIPT", "receiptAtZero", true));
        f.ref(MmW3.MOVEMENT_TYPE, "SLOC", Map.of("name", "Transfer", "direction", "TRANSFER"));
        Doc free = f.catMove("FREE", 10, Map.of());
        f.e.act("mm", MmW3.CAT_MOVE, free.number(), "post", f.e.user);   // MAV: value of the free receipt is the average, here 0 posts nothing
        assertEquals(110_000L, f.e.stock.onHand(f.goods, "1010", "0001"));
        assertTrue(f.e.events.posted.isEmpty(), "zero value: nothing to post, and no mapping needed");
        assertThrows(PlatformException.Invalid.class, () -> f.catMove("SLOC", 5, Map.of()), "transfer needs another location");
        Doc tr = f.catMove("SLOC", 5, Map.of("toStorageLocation", "0002"));
        Doc done = f.e.act("mm", MmW3.CAT_MOVE, tr.number(), "post", f.e.user);
        assertEquals("POSTED", done.status());
        assertEquals(5_000L, f.e.stock.onHand(f.goods, "1010", "0002"));
        assertTrue(f.e.events.posted.isEmpty(), "a plain transfer between locations posts nothing");
    }

    @Test void aMovementAboveTheLimitNeedsASecondPerson() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_CATMOVE, true);
        f.e.events.mapped.add("MM_SCRAP");
        f.ref(MmW3.MOVEMENT_TYPE, "SCRAP", Map.of("name", "Scrap", "direction", "ISSUE", "businessEvent", "MM_SCRAP", "approvalAbove", 3_000L));
        Doc d = f.catMove("SCRAP", 5, Map.of());
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.CAT_MOVE, d.number(), "post", f.e.user));
        Principal second = f.e.other("second", "mm.catmove.post", "mm.cat_movement.read");
        assertEquals("POSTED", f.e.act("mm", MmW3.CAT_MOVE, d.number(), "post", second).status());
    }

    // ---- MM-066/067 ----------------------------------------------------------------------------------------------------------------------------

    @Test void aRevaluationChangesTheValueOnlyWhenTheEventCanBePosted() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_REVAL, true);
        Map<String, Object> h = m("companyCode", "1000", "mode", "PRICE", "plant", "1010", "docDate", "2026-11-30", "currency", "INR");
        Doc d = f.e.create("mm", MmW3.REVALUATION, h, List.of(m("material", f.goods, "newUnitPrice", 1_200L)));
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.REVALUATION, d.number(), "post", f.e.user), "no event configured");
        f.cfg(MmW3Service.CFG_REVAL_EVENT, "MM_REVALUATION");
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.REVALUATION, d.number(), "post", f.e.user), "event unknown to Finance");
        assertEquals(1_000L, f.e.stock.unitPrice(f.goods, "1010"));
        f.e.events.mapped.add("MM_REVALUATION");
        Doc posted = f.e.act("mm", MmW3.REVALUATION, d.number(), "post", f.e.user);
        assertEquals(20_000L, Data.lng(posted.data(), "postedValue"), "100 pieces, 2.00 more each");
        assertEquals(1_200L, f.e.stock.unitPrice(f.goods, "1010"));
        assertEquals("REVAL_UP", f.e.events.posted.get(0).items().get(0).component());
        // a write-down
        Doc down = f.e.create("mm", MmW3.REVALUATION, h, List.of(m("material", f.goods, "newUnitPrice", 1_000L)));
        f.e.act("mm", MmW3.REVALUATION, down.number(), "post", f.e.user);
        assertEquals("REVAL_DOWN", f.e.events.posted.get(1).items().get(0).component());
    }

    @Test void aProvisionBooksWithoutChangingTheStockValue() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_REVAL, true);
        f.cfg(MmW3Service.CFG_REVAL_EVENT, "MM_PROVISION");
        f.e.events.mapped.add("MM_PROVISION");
        Doc d = f.e.create("mm", MmW3.REVALUATION, m("companyCode", "1000", "mode", "PROVISION", "plant", "1010", "docDate", "2026-11-30", "currency", "INR"), List.of(m("material", f.goods, "provision", 8_000L)));
        f.e.act("mm", MmW3.REVALUATION, d.number(), "post", f.e.user);
        assertEquals("PROVISION_CREATE", f.e.events.posted.get(0).items().get(0).component());
        assertEquals(1_000L, f.e.stock.unitPrice(f.goods, "1010"), "the price is unchanged");
    }

    // ---- MM-071/078 ----------------------------------------------------------------------------------------------------------------------------

    @Test void landedCostIsAllocatedExactlyAndCapitalisedOnlyForStockOnHand() {
        Fix f = new Fix();
        f.cfg(MmW3.CFG_LANDED, true);
        f.cfg(MmW3Service.CFG_LANDED_EVENT, "MM_LANDED_COST");
        Doc po = f.po(Map.of(), 10, 1_000);
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Doc gr = f.e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 10L)));
        f.e.act("mm", MmDocTypes.GR, gr.number(), "post", f.e.user);
        Doc lc = f.e.create("mm", MmW3.LANDED_COST, m("companyCode", "1000", "plant", "1010", "goodsReceipt", gr.number(), "docDate", "2026-11-25", "currency", "INR", "allocation", "VALUE"), List.of(m("costType", "FREIGHT", "amount", 3_000L), m("costType", "DUTY", "amount", 1_001L)));
        long value = f.e.stock.valuations(f.goods, "1010").get(0).value();
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.LANDED_COST, lc.number(), "post", f.e.user), "Finance does not know the event");
        assertEquals(value, f.e.stock.valuations(f.goods, "1010").get(0).value());
        f.e.events.mapped.add("MM_LANDED_COST");
        Doc done = f.e.act("mm", MmW3.LANDED_COST, lc.number(), "post", f.e.user);
        assertEquals(value + 4_001L, f.e.stock.valuations(f.goods, "1010").get(0).value());
        var req = f.e.events.posted.get(0);
        long cap = req.items().stream().filter(i -> i.component().equals("CAPITALISED")).mapToLong(i -> i.amount()).sum(), tot = req.items().stream().filter(i -> i.component().equals("TOTAL")).mapToLong(i -> i.amount()).sum();
        assertEquals(4_001L, cap);
        assertEquals(4_001L, tot);
        assertNotNull(Data.str(done.data(), "financeDocument"));
    }

    @Test void theLargestRemainderSplitAddsUpExactly() throws Exception {
        var split = MmW3Service.class.getDeclaredMethod("split", long.class, long[].class);
        split.setAccessible(true);
        long[] r = (long[]) split.invoke(null, 100L, new long[] {1, 1, 1});
        assertEquals(100L, r[0] + r[1] + r[2]);
        assertEquals(34L, r[0]);
    }

    // ---- MM-097 --------------------------------------------------------------------------------------------------------------------------------

    @Test void documentsWaitingForApprovalGetOneReminderAndOneEscalationPerStep() {
        Fix f = new Fix();
        List<Map<String, Object>> sent = new java.util.ArrayList<>();
        var job = new com.alphaxine.alphavyne.mm.internal.service.MmApprovalReminders(f.e.p.records(), f.e.p.config(), (topic, co, payload) -> { Map<String, Object> x = new java.util.LinkedHashMap<>(payload); x.put("topic", topic); sent.add(x); }, f.e.workflow, f.e.p.clock());
        java.time.Instant t0 = java.time.Instant.now(f.e.p.clock());
        f.e.chain("mm.PO", "mm.po.release");
        Doc po = f.po(Map.of(), 1, 100);
        Doc waiting = f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        assertEquals("IN_APPROVAL", waiting.status());
        assertEquals(0, job.sweep("1000", t0.plus(java.time.Duration.ofHours(100))), "no limits set: nothing is sent");
        f.cfg(MmW3.CFG_REMIND_HOURS, 24L);
        f.cfg(MmW3.CFG_ESCALATE_HOURS, 72L);
        assertEquals(0, job.sweep("1000", t0.plus(java.time.Duration.ofHours(5))), "too early");
        assertEquals(1, job.sweep("1000", t0.plus(java.time.Duration.ofHours(30))));
        assertEquals("mm.approval.pending", sent.get(0).get("topic"));
        assertEquals("mm.po.release", sent.get(0).get("permission"));
        assertEquals(0, job.sweep("1000", t0.plus(java.time.Duration.ofHours(40))), "once per stage");
        assertEquals(1, job.sweep("1000", t0.plus(java.time.Duration.ofHours(80))));
        assertEquals("mm.approval.escalated", sent.get(1).get("topic"));
        assertEquals(0, job.sweep("1000", t0.plus(java.time.Duration.ofHours(90))));
    }

    @Test void theFinanceAdapterSimulatesFirstAndPostsOnlyWhenTheSimulationIsClean() {
        int[] posts = {0};
        boolean[] ok = {false};
        com.alphaxine.alphavyne.fi.api.PostingApi api = (com.alphaxine.alphavyne.fi.api.PostingApi) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {com.alphaxine.alphavyne.fi.api.PostingApi.class}, (proxy, method, args) -> {
            if (method.getName().equals("simulate")) return new com.alphaxine.alphavyne.fi.api.PostingPreview(ok[0], ok[0] ? List.of() : List.of("No account determination for key INVENTORY"), List.of());
            if (method.getName().equals("post")) { posts[0]++; return null; }
            throw new UnsupportedOperationException(method.getName());
        });
        var adapter = new com.alphaxine.alphavyne.app.FiEventPosting(api);
        var req = new com.alphaxine.alphavyne.fi.api.PostingRequest("MM_SCRAP", "1000", java.time.LocalDate.of(2026, 11, 20), "INR", "mm", "MM_CATMOVE", "CMV1", null, "x", null, Map.of(), List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("VALUE", 1)), List.of(), "u");
        assertEquals(List.of("No account determination for key INVENTORY"), adapter.problems(req));
        assertThrows(PlatformException.Conflict.class, () -> adapter.post(req));
        assertEquals(0, posts[0], "nothing is posted without determination");
        ok[0] = true;
        assertTrue(adapter.problems(req).isEmpty());
        adapter.post(req);
        assertEquals(1, posts[0]);
    }

    @Test void theOpeningGrirLoadIsOffByDefaultNeedsBothAccountsAndPostsOneBalancedDocument() {
        Fix f = new Fix();
        Map<String, Object> h = m("companyCode", "1000", "docDate", "2026-12-01", "currency", "INR");
        List<Map<String, Object>> lines = List.of(m("po", "OLD-1", "value", 7_000L), m("po", "OLD-2", "value", 3_000L));
        assertThrows(PlatformException.class, () -> f.e.create("mm", MmW3.GRIR_LOAD, h, lines), "off (A-1765 is open)");
        f.cfg(MmW3.CFG_GRIR_LOAD, true);
        Doc d = f.e.create("mm", MmW3.GRIR_LOAD, h, lines);
        assertEquals(10_000L, d.amount());
        long ledger = f.ledger();
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW3.GRIR_LOAD, d.number(), "post", f.e.user), "accounts not configured");
        assertEquals(ledger, f.ledger());
        f.cfg(MmW3.CFG_GRIR_ACCOUNT, "410100");
        f.cfg(MmW3.CFG_GRIR_OFFSET, "520100");
        Doc posted = f.e.act("mm", MmW3.GRIR_LOAD, d.number(), "post", f.e.user);
        assertNotNull(Data.str(posted.data(), "financeDocument"));
        assertEquals(10_000L, f.e.ledgerBalance.applyAsLong("520100"));
        assertEquals(-10_000L, f.e.ledgerBalance.applyAsLong("410100"));
    }
}
