package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W2 Materials over the real hooks (in-memory stores): the physical inventory count (MM-056). */
class MmW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final Principal checker = e.other("checker", "mm.physcount.read", "mm.count.approve", "mm.count.post", "mm.count.start", "mm.physcount.update");
        final String mat = e.material("COUNTED", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", mat, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", mat, "qty", 100L, "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        }

        Doc count(Object... lineQty) {
            return e.create("mm", MmW2.PHYSCOUNT, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-30", "currency", "INR"), List.of(m("material", mat)));
        }

        Doc counted(Doc c, Object qty) {
            Doc started = e.act("mm", MmW2.PHYSCOUNT, c.number(), "start", e.user);
            e.engine.update("mm", MmW2.PHYSCOUNT, c.number(), m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-30", "currency", "INR"), List.of(m("material", mat, "countedQty", qty)), started.version(), e.user);
            return e.act("mm", MmW2.PHYSCOUNT, c.number(), "finish", e.user);
        }
    }

    @Test void aCountIsRefusedWhileTheSwitchIsOff() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.count());
    }

    @Test void aCountFreezesTheBookQuantityShowsTheDifferenceAndPostsOneAdjustment() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_COUNT, true);
        f.e.p.config().values.put(MmW2.CFG_COUNT_TOLERANCE_BP, 1000L);   // 10 percent
        Doc c = f.count();
        Doc done = f.counted(c, 95L);
        assertEquals("COUNTED", done.status());
        Map<String, Object> line = Data.lines(done.data()).get(0);
        assertEquals(100_000L, Qty.milli(line, "bookQty"));
        assertEquals(-5_000L, Qty.milli(line, "diffQty"));
        assertEquals(-5_000L, Data.lng(line, "diffValue"), "5 pieces at 10.00");
        // within the tolerance the person who counted may approve; the stock is unchanged until posting
        Doc ok = f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "approve", f.e.user);
        assertEquals("APPROVED", ok.status());
        assertEquals(100_000L, f.e.stock.onHand(f.mat, "1010", "0001"));
        Doc posted = f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "post", f.e.user);
        assertEquals("POSTED", posted.status());
        assertNotNull(Data.str(posted.data(), "movement"));
        assertEquals(95_000L, f.e.stock.onHand(f.mat, "1010", "0001"));
    }

    @Test void aDifferenceAboveTheToleranceNeedsASecondPersonAndAMovedStockNeedsARecount() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_COUNT, true);
        f.e.p.config().values.put(MmW2.CFG_COUNT_TOLERANCE_BP, 100L);   // 1 percent
        Doc c = f.count();
        f.counted(c, 90L);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "approve", f.e.user));
        assertEquals("APPROVED", f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "approve", f.checker).status());
        // stock moves after the freeze: posting is refused
        Doc mv = f.e.create("mm", MmDocTypes.MOVE, m("movementType", "STOCK_ADJUSTMENT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-30", "currency", "INR"), List.of(m("material", f.mat, "qty", 99L)));
        f.e.act("mm", MmDocTypes.MOVE, mv.number(), "post", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "post", f.e.user));
        assertNull(Data.str(f.e.engine.get("mm", MmW2.PHYSCOUNT, c.number(), f.e.user).data(), "movement"));
    }

    @Test void aLineThatWasNotCountedBlocksFinishing() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_COUNT, true);
        Doc c = f.count();
        f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "start", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("mm", MmW2.PHYSCOUNT, c.number(), "finish", f.e.user));
    }

    // ---- MM-084 MSME, MM-004 order units, MM-012 tax-id checks -----------------------------------------------------------------------------

    static com.alphaxine.alphavyne.mm.api.VendorPayables payables(boolean available, List<com.alphaxine.alphavyne.mm.api.VendorPayables.OpenItem> items) {
        return new com.alphaxine.alphavyne.mm.api.VendorPayables() {
            public boolean available() { return available; }
            public List<OpenItem> openItems(String company) { return items; }
        };
    }

    @Test void theMsmeReportFailsClosedAndThenListsOldOpenInvoicesOfFlaggedVendors() {
        Fix f = new Fix();
        String msmeVendor = f.e.partner("VENDOR"), other = f.e.partner("VENDOR");
        f.e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(msmeVendor, true, Map.of("msmeRegistered", true)), f.e.user);
        var items = List.of(new com.alphaxine.alphavyne.mm.api.VendorPayables.OpenItem("1000", msmeVendor, "INV-1", "2026-09-01", "2026-10-01", "INR", 100_000L),
                new com.alphaxine.alphavyne.mm.api.VendorPayables.OpenItem("1000", msmeVendor, "INV-2", "2026-11-20", "2026-12-20", "INR", 50_000L),
                new com.alphaxine.alphavyne.mm.api.VendorPayables.OpenItem("1000", other, "INV-3", "2026-01-01", "2026-02-01", "INR", 9_000L));
        var asOf = java.time.LocalDate.parse("2026-12-01");
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.msmeOverdue("1000", asOf), "switched off");
        f.e.p.config().values.put(MmW2.CFG_MSME, true);
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.msmeOverdue("1000", asOf), "no day count configured");
        f.e.p.config().values.put(MmW2.CFG_MSME_DAYS, 45L);
        f.e.mmW2.setPayables(List.of(payables(false, items)));
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.msmeOverdue("1000", asOf), "no Finance source: never an empty list");
        f.e.mmW2.setPayables(List.of(payables(true, items)));
        Map<String, Object> r = f.e.mmW2.msmeOverdue("1000", asOf);
        assertEquals(1, r.get("count"));
        assertEquals(100_000L, r.get("open"));
    }

    @Test void anOrderLineInAnotherUnitCarriesItsBaseQuantityAndNeedsAConversion() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_UOM_CONVERT, true);
        String vendor = f.e.partner("VENDOR");
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR");
        String boxMat = f.mat;
        f.e.p.md().createUom("PC", "Piece", "COUNT", "test");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmDocTypes.PO, h, List.of(m("material", boxMat, "qty", 2L, "uom", "PC", "unitPrice", 1_000L))), "no conversion yet");
        f.e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmW1.UOM_ALT, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("U1", true, Map.of("material", boxMat, "altUom", "PC", "numerator", 12L, "denominator", 1L)), f.e.user);
        Doc po = f.e.create("mm", MmDocTypes.PO, h, List.of(m("material", boxMat, "qty", 2L, "uom", "PC", "unitPrice", 1_000L)));
        Map<String, Object> line = Data.lines(po.data()).get(0);
        assertEquals(24_000L, Qty.milli(line, "baseQty"));
        assertEquals("EA", Data.str(line, "baseUom"));
    }

    @Test void vendorTaxIdsAreCheckedOnlyWhenSwitchedOnAndAGstinPatternIsConfigured() {
        Fix f = new Fix();
        String v = f.e.partner("VENDOR");
        var bad = new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v, true, Map.of("panText", "NOTAPAN", "gstinText", "XX"));
        f.e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, bad, f.e.user);   // off: accepted as entered
        f.e.p.config().values.put(MmW2.CFG_TAXID_VALIDATE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.update("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, v, bad, f.e.user));
        f.e.p.config().values.put(MmW2.CFG_GSTIN_PATTERN, "[0-9]{2}[A-Z0-9]{13}");
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.update("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, v, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v, true, Map.of("gstinText", "XX")), f.e.user));
        f.e.refs.update("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, v, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v, true, Map.of("panText", "ABCPE1234F", "gstinText", "19ABCPE1234F1Z5")), f.e.user);
    }

    // ---- MM-008, MM-005, MM-058, MM-019, MM-042, MM-036, MM-029 --------------------------------------------------------------------------

    private static Principal u(Fix f) { return f.e.user; }

    @Test void plantDataIsValidatedAndMassChangedWithAPreview() {
        Fix f = new Fix();
        Doc setup = f.e.engine.list("mm", MmDocTypes.MATPLANT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.MATPLANT).limit(10), u(f)).get(0);
        Map<String, Object> bad = com.alphaxine.alphavyne.mm.internal.service.MmW2Service.plantHeader(setup); bad.put("minStock", 9_000L); bad.put("maxStock", 1_000L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("mm", MmDocTypes.MATPLANT, setup.number(), bad, null, setup.version(), u(f)));
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.massChange("1010", "abcIndicator", "A", null, true, u(f)), "switched off");
        f.e.p.config().values.put(MmW2.CFG_MASS_CHANGE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.mmW2.massChange("1010", "valuationClass", "X", null, true, u(f)), "not an allowed field");
        Map<String, Object> dry = f.e.mmW2.massChange("1010", "abcIndicator", "A", null, true, u(f));
        assertEquals(1, dry.get("changed"));
        assertEquals("", Data.str(f.e.engine.get("mm", MmDocTypes.MATPLANT, setup.number(), u(f)).data(), "abcIndicator") == null ? "" : "set", "a preview writes nothing");
        f.e.mmW2.massChange("1010", "abcIndicator", "A", null, false, u(f));
        assertEquals("A", Data.str(f.e.engine.get("mm", MmDocTypes.MATPLANT, setup.number(), u(f)).data(), "abcIndicator"));
    }

    @Test void batchMasterIsUniqueAndDeterminationFollowsTheConfiguredOrder() {
        Fix f = new Fix();
        Map<String, Object> b1 = m("material", f.mat, "plant", "1010", "batch", "B1", "expiryDate", "2027-03-01", "manufacturedOn", "2026-01-01");
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("mm", MmW2.BATCH_MASTER, b1, null), "switched off");
        f.e.p.config().values.put(MmW2.CFG_BATCH_MASTER, true);
        f.e.create("mm", MmW2.BATCH_MASTER, b1, null);
        f.e.create("mm", MmW2.BATCH_MASTER, m("material", f.mat, "plant", "1010", "batch", "B2", "expiryDate", "2027-01-01", "manufacturedOn", "2026-06-01"), null);
        Doc b3 = f.e.create("mm", MmW2.BATCH_MASTER, m("material", f.mat, "plant", "1010", "batch", "B3", "expiryDate", "2026-12-20"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmW2.BATCH_MASTER, b1, null), "the same batch twice");
        f.e.engine.transition("mm", MmW2.BATCH_MASTER, b3.number(), "block", m("reason", "failed test"), u(f));
        var on = java.time.LocalDate.parse("2026-12-01");
        assertEquals("B2", f.e.mmW2.determineBatches(f.mat, "1010", on).get(0).get("batch"), "FEFO: B3 is blocked, B2 expires first");
        f.e.p.config().values.put(MmW2.CFG_BATCH_RULE, "FIFO");
        assertEquals("B1", f.e.mmW2.determineBatches(f.mat, "1010", on).get(0).get("batch"), "FIFO: the oldest manufacture");
    }

    @Test void oneTimeVendorLimitDuplicatePanAndDefaultTaxCodeAreConfigurable() {
        Fix f = new Fix();
        String v1 = f.e.partner("VENDOR"), v2 = f.e.partner("VENDOR");
        var C = com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change.class;
        f.e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v1, true, Map.of("panText", "ABCPE1234F", "oneTime", true, "defaultTaxCode", "IN5")), f.e.user);
        f.e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v2, true, Map.of("panText", "ABCPE1234F")), f.e.user);   // duplicate accepted while off
        f.e.p.config().values.put(MmW2.CFG_DUP_VENDOR, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.update("mm", com.alphaxine.alphavyne.mm.api.MmW1.VENDOR_TAX, v2, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(v2, true, Map.of("panText", "abcpe1234f")), f.e.user));
        Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", v1, "docDate", "2026-11-19", "currency", "INR");
        f.e.p.config().values.put(MmW2.CFG_ONETIME_MAX, 5_000L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmDocTypes.PO, h, List.of(m("material", f.mat, "qty", 10L, "uom", "EA", "unitPrice", 1_000L))), "10,000 is above the one-time limit");
        f.e.p.config().values.put(MmW2.CFG_PO_TAX_DEFAULT, true);
        Doc po = f.e.create("mm", MmDocTypes.PO, h, List.of(m("material", f.mat, "qty", 2L, "uom", "EA", "unitPrice", 1_000L)));
        assertEquals("IN5", Data.str(Data.lines(po.data()).get(0), "taxCode"));
    }

    @Test void scheduleLinesAddUpAndTheOverdueListShowsWhatIsNotReceived() {
        Fix f = new Fix();
        String vendor = f.e.partner("VENDOR");
        Doc po = f.e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.mat, "qty", 10L, "uom", "EA", "unitPrice", 1_000L)));
        Map<String, Object> h = m("companyCode", "1000", "po", po.number(), "docDate", "2026-11-19");
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("mm", MmW2.PO_SCHEDULE, h, List.of(m("poLine", 1L, "dueDate", "2026-12-01", "qty", 10L))), "switched off");
        f.e.p.config().values.put(MmW2.CFG_PO_SCHEDULE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmW2.PO_SCHEDULE, h, List.of(m("poLine", 1L, "dueDate", "2026-12-01", "qty", 6L), m("poLine", 1L, "dueDate", "2026-12-10", "qty", 6L))), "more than ordered");
        Doc s = f.e.create("mm", MmW2.PO_SCHEDULE, h, List.of(m("poLine", 1L, "dueDate", "2026-12-01", "qty", 4L), m("poLine", 1L, "dueDate", "2026-12-20", "qty", 6L)));
        f.e.act("mm", MmW2.PO_SCHEDULE, s.number(), "confirm", f.e.user);
        Map<String, Object> r = f.e.mmW2.scheduleOverdue("1000", java.time.LocalDate.parse("2026-12-05"));
        assertEquals(1, r.get("count"), "the first 4 pieces were due on 1 December and nothing is received");
    }

    @Test void requisitionsFromPlannedRequirementsRoundToTheLotAndFailClosedWithoutASource() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_PLAN_PR, true);
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.planRequisitions("1000", "1010", "INR", u(f)), "no planning source");
        Doc setup = f.e.engine.list("mm", MmDocTypes.MATPLANT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.MATPLANT).limit(10), u(f)).get(0);
        Map<String, Object> h = com.alphaxine.alphavyne.mm.internal.service.MmW2Service.plantHeader(setup); h.put("lotSizeProcedure", "FIXED"); h.put("reorderQty", 10L);
        f.e.engine.update("mm", MmDocTypes.MATPLANT, setup.number(), h, null, setup.version(), u(f));
        f.e.mmW2.setPlanned(List.of(new com.alphaxine.alphavyne.mm.api.PlannedRequirements() {
            public boolean available() { return true; }
            public List<Planned> open(String plant) { return List.of(new Planned(f.mat, plant, 3_000L, "EA", "2026-12-20", "MRP-1"), new Planned(f.mat, plant, 4_000L, "EA", "2026-12-10", "MRP-2")); }
        }));
        Map<String, Object> r = f.e.mmW2.planRequisitions("1000", "1010", "INR", u(f));
        Doc pr = f.e.engine.get("mm", MmDocTypes.PR, String.valueOf(r.get("requisition")), u(f));
        assertEquals(10_000L, Qty.milli(Data.lines(pr.data()).get(0), "qty"), "7 pieces rounded up to a lot of 10");
        assertEquals("2026-12-10", Data.str(Data.lines(pr.data()).get(0), "requiredDate"));
    }
}
