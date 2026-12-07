package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Quality over the real services (in-memory stores): plan activation, sample size, results against limits, usage decision rules, lot from a goods receipt, NCR from a rejected lot. */
class QmScenarioTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final String vendor = e.partner("VENDOR"), part = e.material("Shaft", "EA");

        Doc plan(String sample, Object sampleValue) {
            Map<String, Object> h = ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", sample);
            if (sampleValue != null) h.put("sampleValue", sampleValue);
            Doc p = e.create("qm", QmDocTypes.PLAN, h, List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm"), ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE")));
            return p;
        }

        Doc receipt() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", part, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", part, "qty", 200L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 200L)));
            return e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }

        Doc rec(Doc lot, long line, Object value, String verdict) {
            Map<String, Object> p = ErpEnv.m("line", line);
            if (value != null) p.put("value", value);
            if (verdict != null) p.put("verdict", verdict);
            return e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", p, e.user);
        }
    }

    @Test void planNeedsLimitsAndActivationReplacesThePreviousPlan() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", f.part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "ALL"),
                List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE"))), "quantitative without limits");
        assertThrows(PlatformException.Invalid.class, () -> f.plan("PERCENT", null), "percent sample needs a value");
        Doc p1 = f.plan("PERCENT", 10L), p2 = f.plan("ALL", null);
        f.e.act("qm", QmDocTypes.PLAN, p1.number(), "activate", f.e.user);
        f.e.act("qm", QmDocTypes.PLAN, p2.number(), "activate", f.e.user);
        assertEquals("INACTIVE", f.e.engine.get("qm", QmDocTypes.PLAN, p1.number(), f.e.user).status());
        assertEquals("ACTIVE", f.e.engine.get("qm", QmDocTypes.PLAN, p2.number(), f.e.user).status());
    }

    @Test void resultsAreEvaluatedAgainstLimitsAndTheDecisionFollowsTheRules() {
        Fix f = new Fix();
        f.e.act("qm", QmDocTypes.PLAN, f.plan("PERCENT", 10L).number(), "activate", f.e.user);
        Doc gr = f.receipt();
        Doc lot = f.e.qmFlows.lotFromReceipt(gr.number(), f.e.user);
        assertEquals(200_000L, Data.lng(lot.data(), "qtyMilli"));
        assertEquals(20_000L, Data.lng(lot.data(), "sampleQtyMilli"), "10 percent of 200");
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "accept", Map.of(), f.e.user), "nothing recorded yet (still CREATED)");
        f.rec(lot, 2, null, "PASS");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("qm", QmDocTypes.LOT, lot.number(), "accept", f.e.user), "one characteristic still missing");
        Doc r1 = f.rec(lot, 1, 12L, null);
        assertEquals("FAIL", Data.str(Data.lines(r1.data()).get(0), "verdict"), "12 is above the upper limit 11");
        f.rec(lot, 2, null, "PASS");
        Doc done = f.rec(lot, 1, 10L, null);
        assertEquals("PASS", Data.str(done.data(), "autoResult"), "re-measured within limits");
        Doc ok = f.e.act("qm", QmDocTypes.LOT, lot.number(), "accept", f.e.user);
        assertEquals("ACCEPTED", ok.status());

        Doc lot2 = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X", 5_000L, "u").map(n -> f.e.engine.get("qm", QmDocTypes.LOT, n, f.e.user)).orElseThrow();
        f.rec(lot2, 1, 20L, null); f.rec(lot2, 2, null, "PASS");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("qm", QmDocTypes.LOT, lot2.number(), "accept", f.e.user), "failed results cannot be accepted plainly");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, lot2.number(), "accept_deviation", Map.of(), f.e.user), "a deviation needs its justification");
        Doc rej = f.e.engine.transition("qm", QmDocTypes.LOT, lot2.number(), "reject", Map.of("comment", "Out of tolerance"), f.e.user);
        assertEquals("REJECTED", rej.status());

        Doc ncr = f.e.qmFlows.ncrFromLot(lot2.number(), f.e.user);
        assertEquals("MAJOR", Data.str(ncr.data(), "severity"));
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "analyse", Map.of("rootCause", "Worn tool"), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "plan_action", Map.of("action", "Replace tool, add check", "owner", "Maintenance"), f.e.user);
        assertEquals("CLOSED", f.e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "close", Map.of("effectiveness", "Next three lots passed"), f.e.user).status());
        assertThrows(PlatformException.Conflict.class, () -> f.e.qmFlows.ncrFromLot(lot.number(), f.e.user), "an accepted lot has no non-conformance");

        Map<String, Object> sum = f.e.quality.summary();
        assertEquals(0L, sum.get("openNcr"));
        assertTrue(sum.toString().contains("rejectionPercent=50.0"), sum.toString());
    }

    @Test void fourEyesConfigurationBlocksTheSamePersonDeciding() {
        Fix f = new Fix();
        f.e.act("qm", QmDocTypes.PLAN, f.plan("ALL", null).number(), "activate", f.e.user);
        Doc lot = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "Y", 1_000L, "u").map(n -> f.e.engine.get("qm", QmDocTypes.LOT, n, f.e.user)).orElseThrow();
        f.rec(lot, 1, 10L, null); f.rec(lot, 2, null, "PASS");
        f.e.p.config().values.put(QmConfig.Keys.FOUR_EYES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("qm", QmDocTypes.LOT, lot.number(), "accept", f.e.user));
        assertEquals("ACCEPTED", f.e.act("qm", QmDocTypes.LOT, lot.number(), "accept", f.e.approver).status());
        assertTrue(f.e.quality.createLot(f.e.material("Other", "EA"), "1010", "GOODS_RECEIPT", "Z", 1_000L, "u").isEmpty(), "no plan, no lot");
    }
}
