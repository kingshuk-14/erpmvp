package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryClusterLock;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingJobs;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Sourcing close-out: PM facts in the supplier 360 (SRC-004), shortlist weights and factors (SRC-006), risk refresh job (SRC-007), scheduling agreements (SRC-009), award hand-off (SRC-013). Clock 2026-11-19. */
class SrcCloseTest {
    static Doc agreement(SrcCloseEnv e, String vendor, String material, String kind) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "vendor", vendor, "currency", "INR", "docDate", "2026-11-19", "validFrom", "2026-11-01", "validTo", "2027-12-31", "kind", kind);
        Doc c = e.engine.create("src", SrcDocTypes.CONTRACT, h, List.of(ErpEnv.m("material", material, "uom", "KG", "price", 4_800L, "maxQty", 100)), e.user);
        return e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "activate", Map.of(), e.approver);
    }

    @Test void supplier360ShowsTheEquipmentASupplierDeliveredAndItsBreakdownsFromMaintenance() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR"), other = e.partner("VENDOR");
        Doc pump = e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "supplier", v), null);
        e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Press (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "supplier", other), null);
        e.create("pm", PmDocTypes.NOTIFICATION, ErpEnv.m("equipment", pump.number(), "type", "BREAKDOWN", "description", "Seized (test)", "priority", "URGENT", "reportedBy", "operator"), null);
        e.create("pm", PmDocTypes.NOTIFICATION, ErpEnv.m("equipment", pump.number(), "type", "REQUEST", "description", "Noise (test)", "priority", "NORMAL", "reportedBy", "operator"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Bad", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "supplier", "NOPE"), null), "the supplier must exist");
        Map<String, Object> s = e.insight360.supplier360(v);
        @SuppressWarnings("unchecked") List<Map<String, Object>> assets = (List<Map<String, Object>>) s.get("assets");
        assertEquals(1, assets.size(), "only the equipment of this supplier");
        assertEquals(pump.number(), assets.get(0).get("equipment"));
        assertEquals(1L, assets.get(0).get("breakdowns")); assertEquals(2L, assets.get(0).get("openNotifications")); assertEquals(1L, s.get("assetBreakdowns"));
        assertTrue(((List<?>) e.insight360.supplier360(other).get("assets")).size() == 1);
    }

    @Test void shortlistPointsAreConfigurableAndTheFactorsAddUpToTheScoreWithTheirReasons() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v1 = e.partner("VENDOR"), v2 = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        e.refs.create("src", SrcDocTypes.CATEGORY, new ReferenceService.Change("STEEL", true, Map.of("name", "Steel", "materials", steel)), e.user);
        Doc a = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", v1, "country", "IN", "category", "STEEL"), null, e.user);
        e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", v2, "country", "IN", "category", "STEEL", "complianceFlag", true), null, e.user);
        e.engine.transition("src", SrcDocTypes.SUPPROFILE, a.number(), "qualify", Map.of(), e.approver);
        List<Map<String, Object>> l = e.srcKit.insight().shortlist(steel, null, 5);
        assertEquals(v1, l.get(0).get("vendor"));
        for (Map<String, Object> r : l) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> fs = (List<Map<String, Object>>) r.get("factors");
            assertEquals(((Number) r.get("score")).longValue(), fs.stream().mapToLong(f -> ((Number) f.get("points")).longValue()).sum(), "the factors are the score: " + r);
            assertFalse(fs.isEmpty());
        }
        assertEquals(45L, ((Number) l.get(0).get("score")).longValue(), "qualified 30 + category 15");
        assertEquals(-5L, ((Number) l.get(1).get("score")).longValue(), "pending 5 + category 15 + compliance -25");
        // the company decides what counts: no weight on qualification and a heavy penalty on a compliance concern
        e.p.config().values.put("src.shortlist.points_qualified", 0L); e.p.config().values.put("src.shortlist.points_pending", 40L); e.p.config().values.put("src.shortlist.points_compliance_flag", -5L);
        List<Map<String, Object>> l2 = e.srcKit.insight().shortlist(steel, null, 5);
        assertEquals(v2, l2.get(0).get("vendor"), "the ranking follows the configuration: " + l2);
        assertEquals(50L, ((Number) l2.get(0).get("score")).longValue());
    }

    @Test void benchmarkIncludesThePricesOfPastAwards() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, ErpEnv.m("companyCode", "1000", "plant", "1010", "title", "Steel", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(ErpEnv.m("material", steel, "qty", 100, "uom", "KG")), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.user);
        Doc bid = e.engine.create("src", SrcDocTypes.BID, ErpEnv.m("rfq", rfq.number(), "companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 14, "paymentTerms", "Net 45"), List.of(ErpEnv.m("rfqLine", 1L, "unitPrice", 4_700L)), e.user);
        e.engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", bid.number(), "contractValidTo", "2027-12-31", "justification", "single bid"), e.user);
        Map<String, Object> b = e.srcKit.insight().benchmark(steel, 6_000L);
        assertEquals(List.of(4_700L), b.get("awardedPrices")); assertEquals(4_700L, b.get("lastAwardedPrice"));
    }

    @Test void theRiskRefreshRunsAsAScheduledJobThroughTheLockAndRaisesTheTierChangeAlert() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR");
        e.refs.create("src", SrcDocTypes.R_COUNTRY_RISK, new ReferenceService.Change("IN", true, Map.of("name", "India", "riskScore", 10L)), e.user);
        e.refs.create("src", SrcDocTypes.R_COUNTRY_RISK, new ReferenceService.Change("XX", true, Map.of("name", "Riskland", "riskScore", 100L)), e.user);
        Doc prof = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", v, "country", "IN", "financialScore", 95, "esgScore", 95), null, e.user);
        SourcingJobs jobs = new SourcingJobs(e.srcKit.performance(), e.p.clock());
        SourcingJobs.RiskRefresh job = new SourcingJobs.RiskRefresh(jobs);
        assertEquals("src-risk-refresh", job.name());
        assertTrue(job.interval().toHours() <= 24, "refreshed at least daily");
        JobScheduler s = new JobScheduler(new InMemoryClusterLock(), List.of(job), false, "src-risk-refresh", List.of());
        assertEquals(JobScheduler.Outcome.RAN, s.tick("src-risk-refresh"));
        assertEquals("LOW", Data.str(e.srcKit.performance().latestRisk(v).orElseThrow().data(), "tier"));
        e.engine.update("src", SrcDocTypes.SUPPROFILE, prof.number(), Data.mapOf("vendor", v, "country", "XX", "financialScore", 0, "esgScore", 0, "complianceFlag", true), null, null, e.user);
        assertEquals(JobScheduler.Outcome.RAN, s.tick("src-risk-refresh"), "nobody calls it: the job alone sees the change");
        assertEquals("HIGH", Data.str(e.srcKit.performance().latestRisk(v).orElseThrow().data(), "tier"));
        assertEquals(1, e.srcKit.core().all(SrcDocTypes.SRCALERT).stream().filter(x -> "RISK_TIER_CHANGE".equals(Data.str(x.data(), "type"))).count());
        assertEquals(1, e.srcKit.core().byField(SrcDocTypes.RISKSNAP, "vendor", v).stream().filter(x -> "CURRENT".equals(x.status())).count(), "one current snapshot");
    }

    @Test void aSchedulingAgreementIsScheduledAndReleasedAsOrdersWithTheScheduledDatesOnce() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        Doc plain = agreement(e, v, steel, "CONTRACT");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, plain.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2026-12-01", "qty", 10), e.user), "a plain contract has no schedule");
        Doc sa = agreement(e, v, steel, "SCHEDULING_AGREEMENT");
        e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2026-12-01", "qty", 40), e.user);
        e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-01-15", "qty", 40), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-02-01", "qty", 30), e.user), "100 is the maximum");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2028-02-01", "qty", 5), e.user), "outside the validity");
        assertThrows(PlatformException.Conflict.class, () -> e.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-11-30"), e.user), "nothing is due yet");
        Doc po = e.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-12-31"), e.user);
        assertEquals(1, Data.lines(po.data()).size(), "only the December delivery is due");
        assertEquals("2026-12-01", Data.str(Data.lines(po.data()).get(0), "deliveryDate")); assertEquals(4_800L, Data.lng(Data.lines(po.data()).get(0), "unitPrice")); assertEquals(sa.number(), Data.str(Data.lines(po.data()).get(0), "contract"));
        assertEquals(192_000L, po.amount());
        List<?> after = e.sourcing.schedule(sa.number());
        assertEquals("RELEASED", String.valueOf(((com.alphaxine.alphavyne.src.api.ContractPricing.ScheduleLine) after.get(0)).status()));
        assertThrows(PlatformException.Conflict.class, () -> e.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2026-12-31"), e.user), "released once");
        Doc po2 = e.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2027-01-31"), e.user);
        assertEquals("2027-01-15", Data.str(Data.lines(po2.data()).get(0), "deliveryDate"));
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "cancel_schedule", ErpEnv.m("lineNo", 1L), e.user), "a released line cannot be cancelled");
        e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "schedule", ErpEnv.m("material", steel, "deliveryDate", "2027-02-01", "qty", 10), e.user);
        e.engine.transition("src", SrcDocTypes.CONTRACT, sa.number(), "cancel_schedule", ErpEnv.m("lineNo", 3L), e.user);
        assertThrows(PlatformException.Conflict.class, () -> e.handoff.releaseSchedule(sa.number(), "1010", LocalDate.parse("2027-03-31"), e.user), "the cancelled line is not released");
    }

    @Test void anAwardLeavesPriceConditionsAndVendorPurchasingDataWithoutReKeyingAndRepeatingItChangesNothing() {
        SrcCloseEnv e = SrcCloseEnv.inMemory();
        String v = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        assertThrows(PlatformException.Conflict.class, () -> e.handoff.handOff("RFQ-NONE", e.user));
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, ErpEnv.m("companyCode", "1000", "plant", "1010", "title", "Steel", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(ErpEnv.m("material", steel, "qty", 100, "uom", "KG")), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.user);
        Doc bid = e.engine.create("src", SrcDocTypes.BID, ErpEnv.m("rfq", rfq.number(), "companyCode", "1000", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 14, "paymentTerms", "Net 45"), List.of(ErpEnv.m("rfqLine", 1L, "unitPrice", 4_700L)), e.user);
        e.engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), e.user);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.user);
        assertThrows(PlatformException.Conflict.class, () -> e.handoff.handOff(rfq.number(), e.user), "not awarded yet");
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", bid.number(), "contractValidTo", "2027-12-31", "justification", "single bid"), e.user);
        var h = e.handoff.handOff(rfq.number(), e.user);
        assertFalse(h.alreadyDone()); assertEquals(1, h.priceConditions().size());
        Doc pc = h.priceConditions().get(0);
        assertEquals(4_700L, Data.lng(pc.data(), "unitPrice")); assertEquals("2027-12-31", Data.str(pc.data(), "validTo")); assertEquals("AWARD", Data.str(pc.data(), "source")); assertEquals(rfq.number(), Data.str(pc.data(), "event"));
        assertEquals("Net 45", Data.str(h.vendorData().data(), "paymentTerms")); assertEquals(14L, Data.lng(h.vendorData().data(), "leadTimeDays"));
        var again = e.handoff.handOff(rfq.number(), e.user);
        assertTrue(again.alreadyDone()); assertEquals(pc.number(), again.priceConditions().get(0).number()); assertEquals(h.vendorData().number(), again.vendorData().number());
        // the condition answers the price question, with scales entered for bigger quantities
        Map<String, Object> p = e.handoff.priceFor(v, steel, 10, "1010", LocalDate.parse("2026-11-19"), e.user);
        assertEquals(4_700L, ((Number) p.get("unitPrice")).longValue()); assertEquals(pc.number(), p.get("condition"));
        assertTrue(e.handoff.priceFor(v, steel, 10, "1010", LocalDate.parse("2028-01-01"), e.user).isEmpty(), "expired");
        // a later award for the same vendor and material supersedes the condition and updates the same vendor data
        Doc manual = e.engine.create("mm", MmAwardTypes.PRICECOND, ErpEnv.m("companyCode", "1000", "vendor", v, "material", steel, "currency", "INR", "unitPrice", 4_600L, "validFrom", "2026-11-19", "validTo", "2027-06-30"), List.of(ErpEnv.m("fromQty", 500, "unitPrice", 4_300L)), e.user);
        assertEquals("MANUAL", Data.str(manual.data(), "source"));
        assertEquals(4_300L, ((Number) e.handoff.priceFor(v, steel, 600, null, LocalDate.parse("2026-11-19"), e.user).get("unitPrice")).longValue(), "the quantity scale applies");
        assertEquals(4_700L, ((Number) e.handoff.priceFor(v, steel, 10, "1010", LocalDate.parse("2026-11-19"), e.user).get("unitPrice")).longValue(), "the plant-specific condition wins over the general one");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("mm", MmAwardTypes.PRICECOND, ErpEnv.m("companyCode", "1000", "vendor", v, "material", steel, "currency", "INR", "unitPrice", 100L, "validFrom", "2026-11-19", "validTo", "2026-11-01"), null, e.user));
    }
}
