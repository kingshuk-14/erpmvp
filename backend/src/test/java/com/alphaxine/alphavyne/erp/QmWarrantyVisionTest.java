package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Warranty / defect-liability tracking with defect clustering (QM-010) and vision checkpoints (QM-007, PP-006), over the real services with the stub providers. Clock fixed at 2026-11-19. */
class QmWarrantyVisionTest {
    static Doc claim(ErpEnv e, String material, String deliveredOn, String claimedOn, String text, Object... kv) {
        Map<String, Object> h = ErpEnv.m("material", material, "deliveredOn", deliveredOn, "claimedOn", claimedOn, "description", text);
        for (int i = 0; i + 1 < kv.length; i += 2) h.put(String.valueOf(kv[i]), kv[i + 1]);
        return e.create("qm", QmDocTypes.WARRANTY, h, null);
    }

    @Test void coverageIsComputedAndOutOfWarrantyNeedsGoodwill() {
        ErpEnv e = ErpEnv.inMemory();
        String mat = e.material("Pump (test)", "EA");
        Doc in = claim(e, mat, "2026-01-15", "2026-10-01", "Bearing noise and overheating");
        assertEquals("IN_WARRANTY", Data.str(in.data(), "coverage"));
        assertEquals("2027-01-15", Data.str(in.data(), "coverageEnd"), "default 12 months from delivery");
        Doc out = claim(e, mat, "2025-01-15", "2026-10-01", "Seal leak", "warrantyMonths", 6L);
        assertEquals("OUT_OF_WARRANTY", Data.str(out.data(), "coverage"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "accept", Map.of(), e.user), "outside the period: goodwill only");
        Doc acc = e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "accept", Map.of("goodwill", "YES"), e.user);
        assertEquals("ACCEPTED", acc.status());
        Doc res = e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "resolve", Map.of("resolution", "Seal replaced", "rootCause", "Seal wear", "repairCost", 12_500L), e.user);
        assertEquals("RESOLVED", res.status());
        assertEquals(12_500L, Data.lng(res.data(), "repairCost"));
        assertThrows(PlatformException.Invalid.class, () -> claim(e, mat, "2026-05-01", "2026-04-01", "Dated before delivery"));
        assertThrows(PlatformException.Invalid.class, () -> claim(e, mat, "2026-05-01", "2026-12-31", "Future claim"));
        Doc rej = e.engine.transition("qm", QmDocTypes.WARRANTY, claim(e, mat, "2026-01-15", "2026-10-02", "Scratch").number(), "reject", Map.of("reason", "Customer damage"), e.user);
        assertEquals("REJECTED", rej.status());
    }

    @Test void similarDefectDescriptionsAreClusteredByTheProviderAndRejectedClaimsAreLeftOut() {
        ErpEnv e = ErpEnv.inMemory();
        String pump = e.material("Pump (test)", "EA"), valve = e.material("Valve (test)", "EA");
        Doc a = claim(e, pump, "2026-01-15", "2026-09-01", "Bearing noise and overheating after two weeks", "currency", "INR", "repairCost", 5_000L);
        Doc b = claim(e, pump, "2026-02-15", "2026-09-10", "Overheated bearing, noisy operation", "currency", "INR", "repairCost", 7_000L);
        Doc c = claim(e, pump, "2026-03-15", "2026-10-05", "Bearing overheating and noise");
        Doc leak = claim(e, valve, "2026-01-15", "2026-10-06", "Seal leaking at the flange");
        Doc rejected = claim(e, pump, "2026-01-15", "2026-10-07", "Bearing noise overheating");
        e.engine.transition("qm", QmDocTypes.WARRANTY, rejected.number(), "reject", Map.of("reason", "Misuse"), e.user);
        Map<String, Object> r = e.warranty.clusters(null, null, null);
        assertEquals("STUB", r.get("provider"));
        assertEquals(4, r.get("claims"), "the rejected claim is excluded");
        @SuppressWarnings("unchecked") List<Map<String, Object>> cl = (List<Map<String, Object>>) r.get("clusters");
        assertEquals(1, cl.size(), "the leak is a lone claim, not a cluster");
        assertEquals(List.of(a.number(), b.number(), c.number()), cl.get(0).get("claims"));
        assertTrue(cl.get(0).get("terms").toString().contains("bear"), "label terms " + cl.get(0).get("terms"));
        assertEquals(12_000L, ((Map<?, ?>) cl.get(0).get("costByCurrency")).get("INR"));
        assertEquals(3L, cl.get(0).get("inWarranty"));
        assertEquals(List.of(leak.number()), r.get("unclustered"));
        Map<String, Object> onlyValve = e.warranty.clusters(valve, null, null);
        assertEquals(1, onlyValve.get("claims"));
        assertEquals(0, ((List<?>) e.warranty.clusters(null, "2026-10-01", null).get("clusters")).size(), "date filter leaves no pair");
        e.p.config().values.put("qm.nlp.provider", "NO-SUCH");
        assertThrows(PlatformException.Invalid.class, () -> e.warranty.clusters(null, null, null), "an unknown provider id is refused, never silently replaced");
    }

    static void checkpoint(ErpEnv e, String code, Map<String, Object> extra) {
        Map<String, Object> m = new java.util.LinkedHashMap<>(Map.of("name", "Weld seam camera (test)", "productionLine", "L1", "processStep", "0030 Welding", "defectClasses", "scratch,crack", "model", "weld-v1"));
        m.putAll(extra);
        e.refs.create("qm", QmDocTypes.VISION_CHECKPOINT, new ReferenceService.Change(code, true, m), e.user);
    }

    static Doc shot(ErpEnv e, String cp, String img, Object... kv) {
        Map<String, Object> h = ErpEnv.m("checkpoint", cp, "imageRef", img);
        for (int i = 0; i + 1 < kv.length; i += 2) h.put(String.valueOf(kv[i]), kv[i + 1]);
        return e.create("qm", QmDocTypes.VISIONRESULT, h, null);
    }

    @Test void visionCheckpointPassFailReviewAndNcrWithHumanOverride() {
        ErpEnv e = ErpEnv.inMemory();
        checkpoint(e, "VC-WELD", Map.of("onFail", "RAISE_NCR", "minConfidenceBp", 8000L));
        Doc ok = shot(e, "VC-WELD", "img/0001.png", "productionOrder", "PO-1", "operation", "0030");
        assertEquals("PASS", Data.str(ok.data(), "verdict"));
        assertEquals("PASS", Data.str(ok.data(), "finalVerdict"));
        assertEquals("L1", Data.str(ok.data(), "productionLine"), "line and step come from the checkpoint");
        Doc bad = shot(e, "VC-WELD", "img/0002.png?defect=crack@9300;defect=dent@9900", "productionOrder", "PO-1");
        assertEquals("FAIL", Data.str(bad.data(), "verdict"));
        assertEquals(1, ((List<?>) bad.data().get("defects")).size(), "dent is not a configured class");
        assertNotNull(Data.str(bad.data(), "ncr"), "RAISE_NCR");
        assertEquals("OPEN", e.engine.get("qm", QmDocTypes.NCR, Data.str(bad.data(), "ncr"), e.user).status());
        Doc maybe = shot(e, "VC-WELD", "img/0003.png?defect=scratch@5000", "productionOrder", "PO-2");
        assertEquals("REVIEW", Data.str(maybe.data(), "verdict"));
        assertNull(Data.str(maybe.data(), "finalVerdict"), "undecided until a person looks");
        assertNull(Data.str(maybe.data(), "ncr"));
        Doc rev = e.engine.transition("qm", QmDocTypes.VISIONRESULT, maybe.number(), "review", Map.of("decision", "CONFIRM_FAIL", "note", "visible scratch"), e.user);
        assertEquals("REVIEWED", rev.status());
        assertEquals("FAIL", Data.str(rev.data(), "finalVerdict"));
        assertNotNull(Data.str(rev.data(), "ncr"), "a confirmed failure raises the NCR");
        Doc over = e.engine.transition("qm", QmDocTypes.VISIONRESULT, bad.number(), "review", Map.of("decision", "CONFIRM_PASS", "note", "false positive"), e.user);
        assertEquals("PASS", Data.str(over.data(), "finalVerdict"));
        assertEquals(true, over.data().get("overturned"));
        assertEquals("FAIL", Data.str(over.data(), "verdict"), "the model's own verdict is kept");
        assertEquals(2, e.vision.resultsForOrder("PO-1").size());
        Map<String, Object> sum = e.vision.summary(null);
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) sum.get("rows")).get(0);
        assertEquals(3L, row.get("total"));
        assertEquals(1L, row.get("fail"));
        assertEquals(2L, row.get("pass"));
        assertEquals(3333L, row.get("failRateBp"));
    }

    @Test void checkpointsAreConfigurableAndNeverGuess() {
        ErpEnv e = ErpEnv.inMemory();
        assertThrows(PlatformException.Invalid.class, () -> shot(e, "VC-NONE", "img/1.png"), "unknown checkpoint");
        checkpoint(e, "VC-REC", Map.of("onFail", "RECORD_ONLY", "provider", "OTHER-CAM"));
        assertThrows(PlatformException.Invalid.class, () -> shot(e, "VC-REC", "img/1.png"), "a provider that is not installed is refused");
        checkpoint(e, "VC-NOCLS", Map.of("onFail", "RECORD_ONLY", "defectClasses", ""));
        Doc r = shot(e, "VC-NOCLS", "x.png?defect=anything@9000");
        assertEquals("FAIL", Data.str(r.data(), "verdict"), "blank classes = every class counts");
        assertNull(Data.str(r.data(), "ncr"), "RECORD_ONLY raises nothing");
        e.p.config().values.put("qm.vision.min_confidence_bp", 9500L);
        assertEquals("REVIEW", Data.str(shot(e, "VC-NOCLS", "x.png?defect=anything@9000").data(), "verdict"), "the default threshold is configuration");
    }

    @Test void aVisionCheckpointThatHoldsAnOperationBlocksItsConfirmationUntilAResultPassesAndResultsNameRealOperations() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        ErpEnv e = f.e;
        e.visionLookups.add(new com.alphaxine.alphavyne.pp.internal.service.ProductionOperationFacts(e.p.records()));
        Doc o = e.create("pp", com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        checkpoint(e, "VC-GATE", Map.of("processStep", "10", "holdsOperation", true, "minConfidenceBp", 8000L));
        assertThrows(PlatformException.Invalid.class, () -> shot(e, "VC-GATE", "img/x.png", "productionOrder", "PRD-NOPE"), "the order must exist");
        assertThrows(PlatformException.Invalid.class, () -> shot(e, "VC-GATE", "img/x.png", "productionOrder", o.number(), "operation", "99"), "the operation must be on the routing");
        f.act(o, "release");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 10L, "minutes", 10L), "no result yet: held");
        Doc bad = shot(e, "VC-GATE", "img/0001.png?defect=crack@9300", "productionOrder", o.number(), "operation", "10");
        assertEquals("FAIL", Data.str(bad.data(), "finalVerdict"));
        PlatformException held = assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 10L, "minutes", 10L), "a failed result holds the operation");
        assertTrue(held.getMessage().contains("FAIL"), held.getMessage());
        Doc ok = shot(e, "VC-GATE", "img/0002.png", "productionOrder", o.number(), "operation", "10");
        assertEquals("PASS", Data.str(ok.data(), "finalVerdict"));
        f.act(o, "confirm", "operation", 10L, "minutes", 10L);
        assertEquals(1, ((List<?>) f.get(o).data().get("operations")).size());
        Doc o2 = e.create("pp", com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o2, "release");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o2, "confirm", "operation", 10L, "minutes", 10L), "the pass belongs to the first order only");
    }

    @Test void aRootCauseIsSuggestedFromSimilarClaimsAndNeverWrittenToTheClaim() {
        ErpEnv e = ErpEnv.inMemory();
        String pump = e.material("Pump (test)", "EA");
        Doc a = claim(e, pump, "2026-01-15", "2026-09-01", "Bearing noise and overheating after two weeks");
        Doc b = claim(e, pump, "2026-02-15", "2026-09-10", "Overheated bearing, noisy operation");
        Doc c = claim(e, pump, "2026-03-15", "2026-10-05", "Bearing overheating and noise");
        Doc lone = claim(e, e.material("Valve (test)", "EA"), "2026-01-15", "2026-10-06", "Seal leaking at the flange");
        Map<String, Object> none = e.warranty.suggestRootCause(c.number());
        assertTrue(((List<?>) none.get("suggestions")).isEmpty());
        assertTrue(none.get("note").toString().contains("none has a root cause"), none.get("note").toString());
        for (Doc x : List.of(a, b)) { e.engine.transition("qm", QmDocTypes.WARRANTY, x.number(), "accept", Map.of("rootCause", "Bearing under-lubricated"), e.user); }
        Map<String, Object> s = e.warranty.suggestRootCause(c.number());
        List<Map<String, Object>> sug = (List<Map<String, Object>>) s.get("suggestions");
        assertEquals(1, sug.size());
        assertEquals("Bearing under-lubricated", sug.get(0).get("rootCause"));
        assertEquals(2L, sug.get(0).get("count"));
        assertNull(Data.str(e.engine.get("qm", QmDocTypes.WARRANTY, c.number(), e.user).data(), "rootCause"), "a suggestion is not written to the claim");
        assertTrue(e.warranty.suggestRootCause(lone.number()).get("note").toString().contains("No cluster"));
        assertThrows(PlatformException.NotFound.class, () -> e.warranty.suggestRootCause("WC-NOPE"));
    }

    @Test void aClaimThatNamesADeliveryIsCheckedAgainstSalesAndTheGoodsIssueDateStartsTheWarranty() {
        ErpEnv e = ErpEnv.inMemory();
        String pump = e.material("Pump (test)", "EA"), other = e.material("Other (test)", "EA");
        e.deliveryLookups.add(ref -> switch (ref) {
            case "DL-1" -> java.util.Optional.of(new com.alphaxine.alphavyne.qm.api.DeliveryLookup.Delivery("DL-1", "POSTED", "CU-1", "2026-03-01", List.of(pump)));
            case "DL-2" -> java.util.Optional.of(new com.alphaxine.alphavyne.qm.api.DeliveryLookup.Delivery("DL-2", "PICKING", "CU-1", null, List.of(pump)));
            default -> java.util.Optional.empty();
        });
        assertThrows(PlatformException.Invalid.class, () -> claim(e, pump, "2026-03-01", "2026-10-01", "Noise", "deliveryRef", "DL-NOPE"), "unknown delivery");
        assertThrows(PlatformException.Invalid.class, () -> claim(e, pump, "2026-03-01", "2026-10-01", "Noise", "deliveryRef", "DL-2"), "goods not issued yet");
        assertThrows(PlatformException.Invalid.class, () -> claim(e, other, "2026-03-01", "2026-10-01", "Noise", "deliveryRef", "DL-1"), "the material is not on the delivery");
        assertThrows(PlatformException.Invalid.class, () -> claim(e, pump, "2026-03-01", "2026-10-01", "Noise", "deliveryRef", "DL-1", "customer", "CU-9"), "another customer");
        Doc ok = claim(e, pump, "2026-01-01", "2026-10-01", "Noise", "deliveryRef", "DL-1");
        assertEquals("2026-03-01", Data.str(ok.data(), "deliveredOn"), "the goods issue date replaces the typed date");
        assertEquals("2027-03-01", Data.str(ok.data(), "coverageEnd"));
        assertEquals(true, ok.data().get("deliveryVerified"));
        e.p.config().values.put("qm.warranty.verify_delivery", false);
        assertEquals("OPEN", claim(e, pump, "2026-01-01", "2026-10-01", "Noise", "deliveryRef", "DL-NOPE").status(), "checking can be switched off");
    }
}
