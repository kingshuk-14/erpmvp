package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoCommitmentSource;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.co.internal.service.CoAvailabilityService;
import com.alphaxine.alphavyne.co.internal.service.CostCentreReportService;
import com.alphaxine.alphavyne.co.internal.service.MmCostCentreCommitments;
import com.alphaxine.alphavyne.mm.api.CostCentreCommitmentApi;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.internal.service.CostCentreCommitments;
import com.alphaxine.alphavyne.mm.internal.service.ProjectCommitments;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Integration of wave W1 Materials (cost objects on requisition and order lines) with the commitment consumers of Controlling and Projects (CO-025, PS-015): the purchasing provider
 * counts open order lines and approved requisition lines; a converted requisition is replaced by its order; the switch off leaves nothing counted. In-memory real services.
 */
class MmCommitmentsW1Test {
    static Map<String, Object> prHdr() { return m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR"); }

    static Doc approvedPr(MmW1Test.Fix f, Map<String, Object> line) {
        Doc pr = f.e.create("mm", MmDocTypes.PR, prHdr(), List.of(line));
        return f.e.act("mm", MmDocTypes.PR, pr.number(), "approve", f.e.user);
    }

    @Test void requisitionAndOrderLinesChargedToACostCentreAreCommittedUntilReceivedAndOnlyWhileTheSwitchIsOn() {
        MmW1Test.Fix f = new MmW1Test.Fix();
        CostCentreCommitmentApi api = new CostCentreCommitments(f.e.p.records(), f.e.p.config());
        assertTrue(api.openFor("1000").isEmpty());
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, true);
        Doc pr = approvedPr(f, m("material", f.goods, "qty", 10L, "uom", "EA", "estimatedPrice", 1_000L, "costObjectType", "COST_CENTER", "costObject", "CC-IT"));
        var open = api.openFor("1000");
        assertEquals(1, open.size());
        assertEquals("PR", open.get(0).source()); assertEquals(pr.number(), open.get(0).document()); assertEquals("CC-IT", open.get(0).costCentre()); assertEquals(10_000L, open.get(0).openValue());
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, false);
        assertTrue(api.openFor("1000").isEmpty(), "switch off: a requisition counts nothing");
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, true);
        assertTrue(api.openFor("1001").isEmpty(), "another company code");
        // conversion: the cost object follows the line, the requisition stops counting and the released order takes over
        Doc po = f.e.purchasingFlows.createOrderFromRequisition(new PurchasingFlows.PoFromPr(pr.number(), f.vendor, Map.of(), null), f.e.user);
        assertEquals("CC-IT", Data.str(Data.lines(po.data()).get(0), "costObject"));
        assertTrue(api.openFor("1000").isEmpty(), "a draft order and a converted requisition commit nothing");
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        var po1 = api.openFor("1000");
        assertEquals(1, po1.size()); assertEquals("PO", po1.get(0).source()); assertEquals(10_000L, po1.get(0).openValue());
        Doc gr = f.e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 4L)));
        f.e.act("mm", MmDocTypes.GR, gr.number(), "post", f.e.user);
        assertEquals(6_000L, api.openFor("1000").get(0).openValue(), "the received part is no commitment any more");
    }

    @Test void controllingAvailabilityCountsThePurchasingCommitmentsOnlyWhenItsOwnSwitchIsOn() {
        MmW1Test.Fix f = new MmW1Test.Fix();
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, true);
        approvedPr(f, m("material", f.goods, "qty", 10L, "uom", "EA", "estimatedPrice", 1_000L, "costObjectType", "COST_CENTER", "costObject", "CC-R1"));
        List<CoCommitmentSource> sources = new ArrayList<>(List.of(new MmCostCentreCommitments(new CostCentreCommitments(f.e.p.records(), f.e.p.config()))));
        CoAvailabilityService av = new CoAvailabilityService(f.e.p.records(), f.e.p.config(), new CostCentreReportService(f.e.p.records(), f.e.planning), f.e.internalOrders, sources);
        Doc plan = f.e.create("co", CoDocTypes.PLAN, m("name", "Budget 2026", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"), List.of(m("costCentre", "CC-R1", "costElement", "520100", "fixed", 1_000L, "fromMonth", 1L, "toMonth", 12L)));
        f.e.engine.transition("co", CoDocTypes.PLAN, plan.number(), "approve", Map.of(), f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> off = (Map<String, Object>) ((List<?>) av.costCentres("1000", 2026, plan.number(), 6, "CC-R1").get("rows")).get(0);
        assertEquals(0L, off.get("committed"), "co.availability.include_commitments off: not counted");
        f.cfg(CoW1.CFG_AVAIL_COMMITMENTS, true);
        Map<String, Object> r = av.costCentres("1000", 2026, plan.number(), 6, "CC-R1");
        @SuppressWarnings("unchecked") Map<String, Object> on = (Map<String, Object>) ((List<?>) r.get("rows")).get(0);
        assertEquals(10_000L, on.get("committed")); assertEquals(12_000L - 10_000L, on.get("available")); assertEquals(1L, r.get("committedLines"));
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, false);
        @SuppressWarnings("unchecked") Map<String, Object> noMm = (Map<String, Object>) ((List<?>) av.costCentres("1000", 2026, plan.number(), 6, "CC-R1").get("rows")).get(0);
        assertEquals(0L, noMm.get("committed"), "the purchasing switch off: requisitions count nothing again");
    }

    @Test void projectCommitmentsIncludeApprovedRequisitionLinesWhileTheSwitchIsOn() {
        MmW1Test.Fix f = new MmW1Test.Fix();
        f.e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        Doc prj = f.e.create("ps", PsDocTypes.PROJECT, m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(m("wbs", "1", "name", "Civil", "budget", 50_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, prj.number(), "release", f.e.user);
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, true);
        approvedPr(f, m("material", f.goods, "qty", 5L, "uom", "EA", "estimatedPrice", 2_000L, "costObjectType", "PROJECT", "costObject", prj.number(), "wbs", "1"));
        var api = new ProjectCommitments(f.e.p.records(), f.e.p.config());
        var c = api.openFor(prj.number());
        assertEquals(1, c.size()); assertEquals("PR", c.get(0).source()); assertEquals("1", c.get(0).wbs()); assertEquals(10_000L, c.get(0).openValue());
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, false);
        assertTrue(api.openFor(prj.number()).isEmpty(), "switch off: as before wave W1");
    }
}
