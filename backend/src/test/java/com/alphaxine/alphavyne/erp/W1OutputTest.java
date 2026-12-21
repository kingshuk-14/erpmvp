package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.service.CoW1Output;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 1 Controlling output over the real services (in-memory stores): the reconciliation as a CSV file and the printable cost estimate. */
class W1OutputTest {
    @Test void theReconciliationIsAFileWithOneRowPerAccountAndMonthAndAFormulaCellIsNeutralised() {
        W1Env e = W1Env.inMemory();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-R1", true, Map.of("name", "R1", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        CoW1Output out = new CoW1Output(e.recon(), e.p.records());
        String csv = out.reconciliationCsv("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        assertTrue(csv.startsWith("account,name,period,ledger,controlling,difference,status\n"), csv);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "520100", "amount", 5_000L, "currency", "INR", "description", "x"), null);
        String after = out.reconciliationCsv("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        assertTrue(after.contains("UNMAPPED,520100") || after.contains("520100"), "the cost element with no mirrored account is listed: " + after);
        assertEquals("'=SUM(A1)", CoW1Output.cellForTest("=SUM(A1)"));
    }

    @Test void aCalculatedCostEstimateIsPrintedAndADraftIsRefused() {
        W1Env e = W1Env.inMemory();
        String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA");
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("RM", true, Map.of("name", "Raw")), e.user);
        e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new Change("WC1", true, Map.of("name", "Assembly (test)", "plant", "1010", "costCentre", "CC-ASM")), e.user);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 60000L, "profitCentre", "PC-1")), e.user);
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", a, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", a, "qty", 100L, "unitPrice", 1000L)));
        e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        Doc bom = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA")));
        e.act("plm", PlmDocTypes.BOM, bom.number(), "release", e.user);
        Doc est = e.create("co", CoDocTypes.ESTIMATE, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR"), null);
        CoW1Output out = new CoW1Output(e.recon(), e.p.records());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> out.estimatePdf(out.estimate(est.number()), "Alphaxine (test)", "")).getMessage().contains("Calculate the estimate first"));
        e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", e.user);
        String text = PdfBuilder.textOf(out.estimatePdf(out.estimate(est.number()), "Alphaxine (test)", ""));
        assertTrue(text.contains("Cost estimate " + est.number()) && text.contains("COMPONENT") && text.contains("Total"), text);
        assertThrows(PlatformException.NotFound.class, () -> out.estimate("CE-NOPE"));
    }

    @SuppressWarnings("unchecked")
    @Test void aCostingRunWithoutReleaseIsReleasedLaterAsAStepOfItsOwn() {
        W1Env e = W1Env.inMemory();
        String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA");
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("RM", true, Map.of("name", "Raw")), e.user);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 60000L, "profitCentre", "PC-1")), e.user);
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", a, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", a, "qty", 100L, "unitPrice", 1000L)));
        e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        Doc bom = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA")));
        e.act("plm", PlmDocTypes.BOM, bom.number(), "release", e.user);
        Doc run = e.create("co", CoDocTypes.COSTRUN, ErpEnv.m("companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR", "release", "NO"), null);
        Doc done = e.act("co", CoDocTypes.COSTRUN, run.number(), "execute", e.user);
        Map<String, Object> r0 = ((List<Map<String, Object>>) done.data().get("results")).get(0);
        assertEquals("CALCULATED", r0.get("status"));
        assertTrue(((ErpEnv) e).costing.standardCost(fg, "1010", LocalDate.parse("2026-11-19")).isEmpty(), "nothing is released by the run");
        Doc after = e.act("co", CoDocTypes.COSTRUN, run.number(), "release_estimates", e.user);
        assertEquals("RELEASED", ((List<Map<String, Object>>) after.data().get("results")).get(0).get("status"));
        assertEquals(2_000L, ((ErpEnv) e).costing.standardCost(fg, "1010", LocalDate.parse("2026-11-19")).orElseThrow().totalUnit());
        assertThrows(PlatformException.Invalid.class, () -> e.act("co", CoDocTypes.COSTRUN, run.number(), "release_estimates", e.user), "a second call finds nothing to release");
    }
}
