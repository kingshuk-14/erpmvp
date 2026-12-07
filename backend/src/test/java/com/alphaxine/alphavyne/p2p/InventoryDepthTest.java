package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-005, MM-006, MM-014: FIFO valuation, batch and serial traceability, reservations against cost objects, reorder proposals, ageing and expiry. */
class InventoryDepthTest {
    static final String INVENTORY = "140100", CONSUMPTION = "510600";

    static void refused(java.util.concurrent.Callable<Object> x, String part) {
        try { x.call(); } catch (PlatformException.Invalid ex) { assertTrue(ex.getMessage().contains(part), "expected '" + part + "' in: " + ex.getMessage()); return; } catch (Exception ex) { throw new AssertionError("unexpected " + ex, ex); }
        throw new AssertionError("expected a refusal containing '" + part + "'");
    }

    /** A goods receipt with traceability data on its single line. */
    Doc receive(P2pEnv e, String material, Object qty, long price, String batch, String expiry, String serials) {
        Doc po = e.releasedPo(e.vendor, material, qty, price);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", "0001"); h.put("po", po.number()); h.put("docDate", "2026-11-19"); h.put("deliveryNote", "DN-" + po.number());
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("poLine", 1L); l.put("qty", qty);
        if (batch != null) l.put("batch", batch);
        if (expiry != null) l.put("expiryDate", expiry);
        if (serials != null) l.put("serials", serials);
        Doc gr = e.engine.create("mm", MmDocTypes.GR, h, List.of(l), e.buyer);
        return e.act(MmDocTypes.GR, gr.number(), "post", e.buyer);
    }

    Doc issue(P2pEnv e, String material, Object qty, String batch, String serials, String costObject, String reservation) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", "ISSUE_COST_OBJECT"); h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", "0001"); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        if (costObject != null) h.put("costObject", costObject);
        if (reservation != null) h.put("reservation", reservation);
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material); l.put("qty", qty);
        if (batch != null) l.put("batch", batch);
        if (serials != null) l.put("serials", serials);
        Doc d = e.engine.create("mm", MmDocTypes.MOVE, h, List.of(l), e.buyer);
        return e.act(MmDocTypes.MOVE, d.number(), "post", e.buyer);
    }

    /** The editable header of a valuation setup (the system fields stay out), with the given fields changed. */
    static Map<String, Object> editable(Doc s, Object... kv) {
        Map<String, Object> h = new LinkedHashMap<>(s.data());
        for (String k : new String[] {"key", "effectiveControl", "qtyMilli", "value", "layerSeq", "lines"}) h.remove(k);
        for (int i = 0; i + 1 < kv.length; i += 2) h.put((String) kv[i], kv[i + 1]);
        return h;
    }

    Doc tracked(P2pEnv e, String mode) {
        Doc s = e.setup(e.steel, "RM", null, null);
        return e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), editable(s, "tracking", mode), null, null, e.buyer);
    }

    // ---- FIFO ---------------------------------------------------------------------------------------------------------------------------------

    @Test void fifoIssuesTheOldestLayerFirstAndTheLastUnitTakesTheRemainingValue() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", "FIFO", null);
        receive(e, e.steel, 100, 5_000, null, null, null);
        receive(e, e.steel, 100, 6_000, null, null, null);
        assertEquals(5_000, e.stock.overview(e.steel, "1010").get(0).unitPrice(), "price of the oldest layer");
        issue(e, e.steel, 150, null, null, "CC-100", null);
        assertEquals(100 * 5_000 + 50 * 6_000, e.balance(CONSUMPTION), "100 at 50.00 plus 50 at 60.00");
        assertEquals(50 * 6_000, e.balance(INVENTORY));
        assertEquals(6_000, e.stock.overview(e.steel, "1010").get(0).unitPrice(), "the next layer is the price now");
        issue(e, e.steel, 50, null, null, "CC-100", null);
        assertEquals(0, e.balance(INVENTORY));
        assertEquals(0, e.stock.valuations(e.steel, "1010").get(0).value());
        assertTrue(e.stock.layers(e.steel + "|1010").isEmpty(), "every layer consumed");
    }

    @Test void fifoReceiptCannotBeReversedOnceConsumedButAnIntactOneCan() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", "FIFO", null);
        Doc gr1 = receive(e, e.steel, 10, 5_000, null, null, null);
        Doc gr2 = receive(e, e.steel, 10, 7_000, null, null, null);
        issue(e, e.steel, 4, null, null, "CC-100", null);
        Map<String, Object> reason = Map.of("reason", "wrong delivery");
        refused(() -> e.engine.transition("mm", MmDocTypes.GR, gr1.number(), "reverse", reason, e.buyer), "already been issued");
        e.engine.transition("mm", MmDocTypes.GR, gr2.number(), "reverse", reason, e.buyer);
        assertEquals(6 * 5_000, e.balance(INVENTORY));
        assertEquals(6_000, e.stock.valuations(e.steel, "1010").get(0).qtyMilli());
    }

    @Test void fifoCountGainAddsALayerAndALossConsumesTheOldest() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", "FIFO", null);
        receive(e, e.steel, 10, 5_000, null, null, null);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", "STOCK_ADJUSTMENT"); h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", "0001"); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Doc d = e.engine.create("mm", MmDocTypes.MOVE, h, List.of(Data.mapOf("material", e.steel, "qty", 7)), e.buyer);
        e.act(MmDocTypes.MOVE, d.number(), "post", e.buyer);
        assertEquals(7 * 5_000, e.stock.valuations(e.steel, "1010").get(0).value(), "the three missing units left at the oldest layer's price");
        assertEquals(7 * 5_000, e.balance(INVENTORY));
    }

    // ---- batches ------------------------------------------------------------------------------------------------------------------------------

    @Test void batchManagedMaterialNeedsABatchAndIssuesEarliestExpiryFirst() {
        P2pEnv e = new P2pEnv();
        tracked(e, "BATCH");
        refused(() -> receive(e, e.steel, 10, 5_000, null, null, null), "batch number is required");
        receive(e, e.steel, 10, 5_000, "B-LATE", "2027-06-30", null);
        receive(e, e.steel, 10, 5_000, "B-SOON", "2026-12-31", null);
        // automatic selection: the batch that expires first
        Doc iss = issue(e, e.steel, 14, null, null, "CC-100", null);
        assertEquals("POSTED", iss.status());
        var batches = e.insights.batches(e.steel, null, e.buyer);
        assertEquals(1, batches.size(), "B-SOON is empty and not listed");
        assertEquals("B-LATE", batches.get(0).get("batch"));
        assertEquals(6_000, ((Number) batches.get(0).get("qtyMilli")).longValue());
        var docs = e.stock.history(e.steel, "1010", 50);
        assertTrue(docs.stream().anyMatch(d -> "B-SOON".equals(d.data().get("batch")) && ((Number) d.data().get("qtyMilli")).longValue() == -10_000), "one material document per batch slice");
        assertTrue(docs.stream().anyMatch(d -> "B-LATE".equals(d.data().get("batch")) && ((Number) d.data().get("qtyMilli")).longValue() == -4_000));
        // an explicit batch with too little stock is refused
        refused(() -> issue(e, e.steel, 7, "B-LATE", null, "CC-100", null), "holds only");
        // the stock total still equals the batch total
        assertEquals(6_000, e.stock.onHand(e.steel, "1010", "0001"));
    }

    @Test void expiredBatchesAreSkippedByAutomaticSelectionAndRefusedWhenNamedUnlessAllowed() {
        P2pEnv e = new P2pEnv();
        tracked(e, "BATCH");
        receive(e, e.steel, 10, 5_000, "B-OLD", "2026-12-01", null);
        receive(e, e.steel, 10, 5_000, "B-NEW", "2027-12-01", null);
        e.stockClock.advance(Duration.ofDays(30));   // B-OLD expired on 2026-12-01
        assertEquals(List.of("EXPIRED"), e.insights.expiring(null, 0L, e.buyer).stream().map(r -> (String) r.get("status")).toList());
        refused(() -> issue(e, e.steel, 5, "B-OLD", null, "CC-100", null), "expired");
        issue(e, e.steel, 5, null, null, "CC-100", null);
        assertEquals(10_000, e.insights.batches(e.steel, null, e.buyer).stream().filter(b -> "B-OLD".equals(b.get("batch"))).mapToLong(b -> ((Number) b.get("qtyMilli")).longValue()).sum(), "untouched");
        assertEquals(5_000, e.insights.batches(e.steel, null, e.buyer).stream().filter(b -> "B-NEW".equals(b.get("batch"))).mapToLong(b -> ((Number) b.get("qtyMilli")).longValue()).sum());
        refused(() -> issue(e, e.steel, 7, null, null, "CC-100", null), "non-expired");
        e.config.values.put("mm.batch.allow_expired_issue", true);
        issue(e, e.steel, 5, "B-OLD", null, "CC-100", null);
    }

    @Test void batchTraceShowsReceiptVendorAndEveryMovement() {
        P2pEnv e = new P2pEnv();
        tracked(e, "BATCH");
        Doc gr = receive(e, e.steel, 10, 5_000, "B-1", "2027-01-31", null);
        issue(e, e.steel, 3, "B-1", null, "CC-100", null);
        Map<String, Object> t = e.insights.trace(e.steel, "B-1", null, e.buyer);
        @SuppressWarnings("unchecked") Map<String, Object> origin = (Map<String, Object>) t.get("origin");
        assertEquals(gr.number(), origin.get("receipt"));
        assertEquals(e.vendor, origin.get("vendor"));
        assertEquals(2, ((List<?>) t.get("movements")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.insights.trace(e.steel, null, null, e.buyer));
    }

    @Test void shelfLifeSetsTheExpiryAndATrackedMaterialCannotChangeModeWithStock() {
        P2pEnv e = new P2pEnv();
        Doc s = tracked(e, "BATCH");
        Map<String, Object> h = editable(s, "shelfLifeDays", 90L);
        e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), h, null, null, e.buyer);
        receive(e, e.steel, 10, 5_000, "B-1", null, null);
        assertEquals("2027-02-17", e.insights.batches(e.steel, null, e.buyer).get(0).get("expiryDate"), "2026-11-19 plus 90 days");
        Map<String, Object> h2 = editable(s, "shelfLifeDays", 0L, "tracking", "SERIAL");
        refused(() -> e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), h2, null, null, e.buyer), "traceability");
        // an untracked material refuses batch data
        P2pEnv f = new P2pEnv();
        f.setup(f.steel, "RM", null, null);
        refused(() -> receive(f, f.steel, 10, 5_000, "B-1", null, null), "not batch or serial managed");
    }

    @Test void batchesTransferBetweenLocationsKeepingTheirExpiry() {
        P2pEnv e = new P2pEnv();
        tracked(e, "BATCH");
        receive(e, e.steel, 10, 5_000, "B-1", "2027-01-31", null);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", "TRANSFER_SLOC"); h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", "0001"); h.put("toStorageLocation", "0002"); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Doc d = e.engine.create("mm", MmDocTypes.MOVE, h, List.of(Data.mapOf("material", e.steel, "qty", 4, "batch", "B-1")), e.buyer);
        e.act(MmDocTypes.MOVE, d.number(), "post", e.buyer);
        var rows = e.insights.batches(e.steel, null, e.buyer);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(r -> "2027-01-31".equals(r.get("expiryDate"))));
        assertEquals(4_000, rows.stream().filter(r -> "0002".equals(r.get("storageLocation"))).mapToLong(r -> ((Number) r.get("qtyMilli")).longValue()).sum());
    }

    // ---- serials ------------------------------------------------------------------------------------------------------------------------------

    @Test void serialMaterialNeedsOneSerialPerUnitAndTracksEachOne() {
        P2pEnv e = new P2pEnv();
        tracked(e, "SERIAL");
        refused(() -> receive(e, e.steel, 3, 5_000, null, null, "S1,S2"), "3 unit(s) received but 2 serial");
        refused(() -> receive(e, e.steel, 3, 5_000, null, null, "S1,S1,S2"), "listed twice");
        Doc gr = receive(e, e.steel, 3, 5_000, null, null, "S1,S2,S3");
        assertEquals(3, e.insights.serials(e.steel, "IN_STOCK", e.buyer).size());
        // the same serial cannot be received twice while in stock
        refused(() -> receive(e, e.steel, 1, 5_000, null, null, "S2"), "already in stock");
        // issue: oldest first when none named
        issue(e, e.steel, 1, null, null, "CC-100", null);
        assertEquals(List.of("S2", "S3"), e.insights.serials(e.steel, "IN_STOCK", e.buyer).stream().map(s -> (String) s.get("serial")).toList());
        // a named serial must be in stock
        refused(() -> issue(e, e.steel, 1, null, "S1", "CC-100", null), "not in stock");
        issue(e, e.steel, 1, null, "S3", "CC-100", null);
        assertEquals(List.of("S2"), e.insights.serials(e.steel, "IN_STOCK", e.buyer).stream().map(s -> (String) s.get("serial")).toList());
        // the receipt cannot be reversed: two of its serials have left
        refused(() -> e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "x"), e.buyer), "cannot be reversed");
        Map<String, Object> t = e.insights.trace(e.steel, null, "S1", e.buyer);
        assertEquals("OUT", ((Map<?, ?>) t.get("stock")).get("status"));
        assertEquals(gr.number(), ((Map<?, ?>) t.get("origin")).get("receipt"));
    }

    @Test void serialReceiptCanBeReversedWhileEverySerialIsStillInStock() {
        P2pEnv e = new P2pEnv();
        tracked(e, "SERIAL");
        Doc gr = receive(e, e.steel, 2, 5_000, null, null, "A1,A2");
        e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "wrong"), e.buyer);
        assertTrue(e.insights.serials(e.steel, "IN_STOCK", e.buyer).isEmpty());
        receive(e, e.steel, 1, 5_000, null, null, "A1");   // the number can come back after a reversal
        assertEquals(1, e.insights.serials(e.steel, "IN_STOCK", e.buyer).size());
    }

    // ---- reservations ---------------------------------------------------------------------------------------------------------------------------

    Doc reserve(P2pEnv e, String type, String object, Object qty) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("costObjectType", type); h.put("costObject", object); h.put("requiredDate", "2026-12-01");
        return e.engine.create("mm", MmDocTypes.RESV, h, List.of(Data.mapOf("material", e.steel, "qty", qty)), e.buyer);
    }

    @Test void reservationEarmarksStockAndOtherIssuesCannotTakeIt() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        receive(e, e.steel, 100, 5_000, null, null, null);
        Doc r = reserve(e, "COST_CENTER", "CC-100", 60);
        assertEquals("OPEN", r.status());
        assertEquals(40_000, e.stock.atp(e.steel, "1010"));
        assertEquals(100_000, e.stock.available(e.steel, "1010"), "physical stock is unchanged");
        // a second reservation beyond what is free is refused
        refused(() -> reserve(e, "COST_CENTER", "CC-200", 50), "can be reserved");
        // issuing without the reservation cannot take the earmarked 60
        refused(() -> issue(e, e.steel, 50, null, null, "CC-300", null), "reserved for other cost objects");
        issue(e, e.steel, 40, null, null, "CC-300", null);
        // the owner of the reservation can take it, in two steps
        Doc i1 = issue(e, e.steel, 25, null, null, null, r.number());
        assertEquals("CC-100", i1.data().get("costObject"), "taken over from the reservation");
        assertEquals("PARTIALLY_ISSUED", e.engine.get("mm", MmDocTypes.RESV, r.number(), e.buyer).status());
        refused(() -> issue(e, e.steel, 40, null, null, null, r.number()), "only 35");
        issue(e, e.steel, 35, null, null, null, r.number());
        assertEquals("ISSUED", e.engine.get("mm", MmDocTypes.RESV, r.number(), e.buyer).status());
        assertEquals(0, e.stock.available(e.steel, "1010"));
        // the reservation is linked to its issues in the document flow
        assertTrue(e.fi.links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_RESV", r.number()), 20).size() >= 2);
        assertEquals(100 * 5_000, e.balance(CONSUMPTION), "all of it consumed");
    }

    @Test void cancellingAReservationReleasesItsStock() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        receive(e, e.steel, 100, 5_000, null, null, null);
        Doc r = reserve(e, "COST_CENTER", "CC-100", 100);
        assertEquals(0, e.stock.atp(e.steel, "1010"));
        e.engine.transition("mm", MmDocTypes.RESV, r.number(), "cancel", Map.of("reason", "not needed"), e.buyer);
        assertEquals(100_000, e.stock.atp(e.steel, "1010"));
        refused(() -> issue(e, e.steel, 10, null, null, null, r.number()), "CANCELLED");
        // with the availability check switched off a reservation may exceed stock (planned receipts)
        e.config.values.put("mm.reservation.skip_availability_check", true);
        reserve(e, "COST_CENTER", "CC-100", 500);
    }

    @Test void costObjectIsValidatedByTheModuleThatOwnsIt() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        receive(e, e.steel, 100, 5_000, null, null, null);
        refused(() -> reserve(e, "PROJECT", "PJ-0000001", 5), "cannot be validated");
        e.costChecks.add(new com.alphaxine.alphavyne.mm.api.CostObjectCheck() {
            @Override public String type() { return "PROJECT"; }
            @Override public void validate(String id, String companyCode) { if (!id.equals("PJ-1")) throw new PlatformException.Invalid("Project " + id + " does not exist."); }
        });
        refused(() -> reserve(e, "PROJECT", "PJ-0000001", 5), "does not exist");
        assertEquals("OPEN", reserve(e, "PROJECT", "PJ-1", 5).status());
        // a reservation names its cost object: an issue to another one is refused
        Doc r = reserve(e, "PROJECT", "PJ-1", 5);
        refused(() -> issue(e, e.steel, 1, null, null, "CC-9", r.number()), "is for PJ-1");
    }

    // ---- reorder, ageing -----------------------------------------------------------------------------------------------------------------------

    @Test void reorderProposalsCountOpenOrdersAndRequisitionsAndCreateDraftRequisitions() {
        P2pEnv e = new P2pEnv();
        Doc s = e.setup(e.steel, "RM", null, null);
        Map<String, Object> h = editable(s, "reorderPoint", 100, "reorderQty", 250);
        e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), h, null, null, e.buyer);
        receive(e, e.steel, 40, 5_000, null, null, null);
        var p = e.insights.reorder("1010", e.buyer);
        assertEquals(1, p.size());
        assertEquals(250_000, ((Number) p.get(0).get("suggestedMilli")).longValue(), "the fixed reorder quantity covers the 60 short");
        assertEquals(5_000, ((Number) p.get(0).get("unitPrice")).longValue());
        List<Doc> prs = e.insights.createRequisitions("1010", null, e.buyer);
        assertEquals(1, prs.size());
        assertEquals("DRAFT", prs.get(0).status());
        assertEquals(e.steel, Data.lines(prs.get(0).data()).get(0).get("material"));
        assertTrue(e.insights.reorder("1010", e.buyer).isEmpty(), "the open requisition covers it now");
        refused(() -> e.insights.createRequisitions("1010", null, e.buyer), "reorder point");
    }

    @Test void reservationsLowerThePositionAndTriggerReorder() {
        P2pEnv e = new P2pEnv();
        Doc s = e.setup(e.steel, "RM", null, null);
        Map<String, Object> h = editable(s, "reorderPoint", 30);
        e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), h, null, null, e.buyer);
        receive(e, e.steel, 100, 5_000, null, null, null);
        assertTrue(e.insights.reorder("1010", e.buyer).isEmpty());
        reserve(e, "COST_CENTER", "CC-100", 80);
        var p = e.insights.reorder("1010", e.buyer);
        assertEquals(1, p.size());
        assertEquals(20_000, ((Number) p.get(0).get("positionMilli")).longValue());
        assertEquals(10_000, ((Number) p.get(0).get("suggestedMilli")).longValue(), "30 minus the position of 20");
    }

    @Test void ageingBucketsStockByDaysSinceTheLastMovementAndListsObsoleteStock() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.setup(e.bolt, "RM", null, null);
        receive(e, e.steel, 10, 5_000, null, null, null);
        e.stockClock.advance(Duration.ofDays(200));
        receive(e, e.bolt, 10, 1_000, null, null, null);
        e.stockClock.advance(Duration.ofDays(200));
        Map<String, Object> a = e.insights.ageing("1010", e.buyer);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) a.get("rows");
        Map<String, Object> steel = rows.stream().filter(r -> e.steel.equals(r.get("material"))).findFirst().orElseThrow();
        Map<String, Object> bolt = rows.stream().filter(r -> e.bolt.equals(r.get("material"))).findFirst().orElseThrow();
        assertEquals(400L, steel.get("daysSinceMovement"));
        assertEquals("over 365 days", steel.get("bucket"));
        assertEquals(200L, bolt.get("daysSinceMovement"));
        assertEquals("181-365 days", bolt.get("bucket"));
        assertEquals(true, steel.get("obsolescenceProne"));
        assertFalse((Boolean) bolt.get("obsolescenceProne"));
        assertEquals(50_000L, a.get("obsolescenceValue"));
        assertEquals(60_000L, a.get("totalValue"));
        assertEquals(1, ((List<?>) a.get("obsolete")).size());
    }

    @Test void copilotToolsAnswerAsTheCallingUserWithinTheirPlantScope() {
        P2pEnv e = new P2pEnv();
        Doc s = tracked(e, "BATCH");
        e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), editable(s, "reorderPoint", 500), null, null, e.buyer);
        receive(e, e.steel, 10, 5_000, "B-1", "2026-11-25", null);
        com.alphaxine.alphavyne.platform.security.Principal other = new com.alphaxine.alphavyne.platform.security.Principal("u-x", "other", "Other", e.buyer.permissions(), Map.of("COMPANY_CODE", java.util.Set.of("*"), "PLANT", java.util.Set.of("9999")));
        var reorder = new com.alphaxine.alphavyne.mm.internal.config.MmAiTools.ReorderProposals(e.insights);
        assertEquals(1L, ((Map<?, ?>) reorder.execute(Map.of(), e.buyer)).get("count"));
        assertEquals(0L, ((Map<?, ?>) reorder.execute(Map.of(), other)).get("count"), "a plant outside the user's scope is not shown");
        var expiring = new com.alphaxine.alphavyne.mm.internal.config.MmAiTools.ExpiringBatches(e.insights);
        assertEquals(1L, ((Map<?, ?>) expiring.execute(Map.of(), e.buyer)).get("count"));
        assertEquals(0L, ((Map<?, ?>) expiring.execute(Map.of(), other)).get("count"));
        var trace = new com.alphaxine.alphavyne.mm.internal.config.MmAiTools.TraceBatchOrSerial(e.insights);
        assertEquals(1, ((List<?>) ((Map<?, ?>) trace.execute(Map.of("material", e.steel, "batch", "B-1"), e.buyer)).get("movements")).size());
        assertEquals(0, ((List<?>) ((Map<?, ?>) trace.execute(Map.of("material", e.steel, "batch", "B-1"), other)).get("movements")).size());
        assertTrue(((Map<?, ?>) trace.execute(Map.of("material", e.steel), e.buyer)).containsKey("error"), "a trace without batch or serial answers with a reason");
        var ageing = new com.alphaxine.alphavyne.mm.internal.config.MmAiTools.StockAgeing(e.insights);
        assertFalse(((Map<?, ?>) ageing.execute(Map.of(), e.buyer)).containsKey("rows"));
    }
}
