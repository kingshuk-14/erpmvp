package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Vendor evaluation in Materials from the sourcing scorecard and risk (MM-003): ranking, gate at order release, and sourcing from a requisition. Clock fixed at 2026-11-19. */
class MmVendorEvaluationTest {
    static Doc order(MmWave2Env e, String vendor, String mat, String delivery) {
        return e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", mat, "qty", 10L, "uom", "EA", "unitPrice", 1_000L, "deliveryDate", delivery)));
    }

    @Test void scorecardRankingGateAndSourcingFromARequisition() {
        MmWave2Env e = MmWave2Env.inMemory();
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String good = e.partner("VENDOR"), bad = e.partner("VENDOR"), mat = e.material("Shaft", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", mat, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        // good vendor: on time; bad vendor: late
        for (String[] x : new String[][] {{good, "2026-11-19"}, {bad, "2026-11-10"}}) {
            Doc po = order(e, x[0], mat, x[1]);
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 10L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }
        e.srcKit.performance().runScorecards(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-19"), null, "t");
        List<Map<String, Object>> rank = e.vendorEval.ranking();
        assertEquals(good, rank.get(0).get("vendor")); assertEquals("A", rank.get(0).get("scorecardTier")); assertEquals("C", rank.get(1).get("scorecardTier"));
        assertTrue(e.vendorEval.evaluation(bad).get("shortfalls").toString().contains("below the minimum B"));
        // gate OFF by default: release works; WARN records; BLOCK refuses
        Doc p1 = order(e, bad, mat, "2026-12-30");
        assertEquals("RELEASED", e.act("mm", MmDocTypes.PO, p1.number(), "release", e.user).status());
        e.p.config().values.put("mm.vendor.gate", "WARN");
        Doc p2 = order(e, bad, mat, "2026-12-30");
        Doc r2 = e.act("mm", MmDocTypes.PO, p2.number(), "release", e.user);
        assertEquals("RELEASED", r2.status()); assertTrue(String.valueOf(r2.data().get("vendorWarnings")).contains("tier C"));
        e.p.config().values.put("mm.vendor.gate", "BLOCK");
        Doc p3 = order(e, bad, mat, "2026-12-30");
        assertThrows(PlatformException.Conflict.class, () -> e.act("mm", MmDocTypes.PO, p3.number(), "release", e.user));
        Doc p4 = order(e, good, mat, "2026-12-30");
        assertEquals("RELEASED", e.act("mm", MmDocTypes.PO, p4.number(), "release", e.user).status());
        // sourcing from an approved requisition invites only qualified vendors
        Doc pr = e.create("mm", MmDocTypes.PR, ErpEnv.m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", mat, "qty", 5L, "uom", "EA")));
        assertThrows(PlatformException.Conflict.class, () -> e.vendorSourcing.sourceRequisition(new VendorSourcingFlows.Request(pr.number(), null, null, null, null), e.user), "draft requisition");
        e.act("mm", MmDocTypes.PR, pr.number(), "approve", e.user);
        Map<String, Object> r = e.vendorSourcing.sourceRequisition(new VendorSourcingFlows.Request(pr.number(), "Shafts", null, null, null), e.user);
        assertEquals(List.of(good), r.get("invited"));
        assertEquals(1, ((List<?>) r.get("skipped")).size());
        Doc rfq = e.engine.get("src", SrcDocTypes.RFQ, (String) r.get("event"), e.user);
        assertEquals("DRAFT", rfq.status()); assertEquals(1, Data.lines(rfq.data()).size());
    }
}
