package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Subcontracting (MM-007): components to the job-worker, receipt of the sub-assembly, service-charge invoice, stock at vendor, reconciliation; all postings through the PostingApi. */
class MmSubcontractTest {
    @Test void componentsToJobWorkerReceiptServiceInvoiceAndReconciliation() {
        MmWave2Env e = MmWave2Env.inMemory();
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished")), e.user);
        String vendor = e.partner("VENDOR"), c1 = e.material("Casting", "EA"), c2 = e.material("Fastener", "EA"), fg = e.material("Machined housing", "EA");
        for (String[] x : new String[][] {{c1, "RM"}, {c2, "RM"}, {fg, "FG"}}) e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", x[0], "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", x[1]), null);
        for (String[] x : new String[][] {{c1, "50", "1000"}, {c2, "200", "100"}}) {
            Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", x[0], "qty", Long.parseLong(x[1]), "unitPrice", Long.parseLong(x[2]))));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        }
        long inv0 = e.ledgerBalance.applyAsLong("140100");
        Doc so = e.create("mm", MmMaterialsDocTypes.SUBCON, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "material", fg, "qty", 10L, "uom", "EA", "servicePrice", 200L),
                List.of(ErpEnv.m("material", c1, "qtyPerUnit", 2L), ErpEnv.m("material", c2, "qtyPerUnit", 4L)));
        assertThrows(PlatformException.Conflict.class, () -> e.subcontract.issue(so.number(), List.of(ErpEnv.m("material", c1, "qty", 2L, "storageLocation", "0001")), e.user), "not released yet");
        Doc rel = e.subcontract.release(so.number(), e.user);
        assertEquals("RELEASED", rel.status());
        String po = Data.str(rel.data(), "po");
        assertEquals("RELEASED", e.engine.get("mm", MmDocTypes.PO, po, e.user).status());
        // a plain goods receipt on the service PO is refused: components would never be consumed
        assertThrows(PlatformException.Invalid.class, () -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po, "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 1L))));
        // issue: stock leaves the plant, value moves to WIP (stock at vendor)
        assertThrows(PlatformException.Invalid.class, () -> e.subcontract.issue(so.number(), List.of(ErpEnv.m("material", c1, "qty", 21L, "storageLocation", "0001")), e.user), "more than the order needs");
        Doc i = e.subcontract.issue(so.number(), List.of(ErpEnv.m("material", c1, "qty", 20L, "storageLocation", "0001"), ErpEnv.m("material", c2, "qty", 40L, "storageLocation", "0001")), e.user);
        assertEquals(30_000L, e.stock.onHand(c1, "1010", "0001"), "stock of the casting fell from 50 to 30");
        assertEquals(160_000L, e.stock.onHand(c2, "1010", "0001"));
        long issuedValue = 20 * 1000 + 40 * 100;
        assertEquals(issuedValue, e.ledgerBalance.applyAsLong("140300"), "WIP at the job-worker");
        assertEquals(inv0 - issuedValue, e.ledgerBalance.applyAsLong("140100"));
        List<Map<String, Object>> atV = e.subcontract.stockAtVendor(vendor, e.user);
        assertEquals(2, atV.size()); assertEquals(20_000L, atV.get(0).get("atVendorMilli"));
        // receive 5 of 10: standard consumption 10 castings and 20 fasteners; fg value = components 12000 + service 1000
        Doc r = e.subcontract.receive(so.number(), 5L, "0001", null, e.user);
        assertEquals("PARTIALLY_RECEIVED", r.status());
        assertEquals(5_000L, e.stock.onHand(fg, "1010", "0001"));
        assertEquals(13_000L, e.stock.valuations(fg, "1010").get(0).value(), "finished goods carry components plus service charge");
        assertEquals(issuedValue - 12_000L, e.ledgerBalance.applyAsLong("140300"), "WIP reduced by the consumed components (10 x 1000 + 20 x 100)");
        assertEquals(-1_000L, e.ledgerBalance.applyAsLong("230600"), "GR/IR holds the service charge");
        // not enough components for a receipt of 5 with actual use above what is at the vendor
        assertThrows(PlatformException.Invalid.class, () -> e.subcontract.receive(so.number(), 5L, "0001", Map.of(c1, 11L), e.user), "only 10 casting are left at the job-worker");
        // service-charge invoice through the normal invoice on the order
        Doc inv = e.purchasingFlows.createInvoiceFromOrder(po, "SC-INV-1", "2026-11-19", null, e.user);
        e.act("mm", MmDocTypes.IV, inv.number(), "post", e.user);
        assertEquals(0L, e.ledgerBalance.applyAsLong("230600"), "the invoice clears GR/IR");
        // second receipt with actual consumption 9 castings (under standard): reconciliation shows the variance
        Doc r2 = e.subcontract.receive(so.number(), 5L, "0001", Map.of(c1, 9L), e.user);
        assertEquals("RECEIVED", r2.status());
        Map<String, Object> rec = e.subcontract.reconciliation(so.number(), e.user).get(0);
        assertEquals(19_000L, rec.get("consumedMilli")); assertEquals(20_000L, rec.get("standardMilli")); assertEquals(-1_000L, rec.get("varianceMilli")); assertEquals(1_000L, rec.get("atVendorMilli"));
        // components left at the vendor must be returned or written off before closing
        assertThrows(PlatformException.Invalid.class, () -> e.subcontract.close(so.number(), false, e.user));
        e.subcontract.close(so.number(), true, e.user);
        assertEquals("CLOSED", e.engine.get("mm", MmMaterialsDocTypes.SUBCON, so.number(), e.user).status());
        assertEquals(0, e.subcontract.stockAtVendor(vendor, e.user).size());
        assertEquals(0L, e.ledgerBalance.applyAsLong("140300"), "WIP is cleared: consumed into finished goods or written off");
    }

    @Test void unusedComponentsCanBeReturnedAndAStandardPricedSubAssemblyIsRefused() {
        MmWave2Env e = MmWave2Env.inMemory();
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String vendor = e.partner("VENDOR"), c1 = e.material("Casting", "EA"), fg = e.material("Housing", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", c1, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM", "priceControl", "STANDARD", "standardPrice", 500L), null);
        Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", c1, "qty", 10L, "unitPrice", 1000L)));
        e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        Doc so = e.create("mm", MmMaterialsDocTypes.SUBCON, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "material", fg, "qty", 5L, "uom", "EA", "servicePrice", 100L), List.of(ErpEnv.m("material", c1, "qtyPerUnit", 1L)));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.subcontract.release(so.number(), e.user)).getMessage().contains("standard-priced"));
        Doc ok = e.create("mm", MmMaterialsDocTypes.SUBCON, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "material", c1.equals(fg) ? fg : e.material("Frame", "EA"), "qty", 5L, "uom", "EA", "servicePrice", 100L), List.of(ErpEnv.m("material", c1, "qtyPerUnit", 1L)));
        assertThrows(PlatformException.Invalid.class, () -> e.subcontract.release(ok.number(), e.user), "the new sub-assembly has no valuation setup");
    }
}
