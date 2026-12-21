package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.mm.internal.service.MmW4Rules;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W4 Materials over the real services (in-memory stores): material extension, service master, evaluated receipt settlement drafts, revaluation proposal, movement simulation. */
class MmW4Test {
    static final class Fix {
        final CommercialW4Env e = CommercialW4Env.inMemory();
        final String vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA");
        Doc po, gr;

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L)));
            gr = e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("mm", kind, new Change(code, true, data), e.user); }
    }

    @Test void everySwitchOffRefusesOrChangesNothing() {
        Fix f = new Fix();
        f.ref(MmW4.MATERIAL_EXT, f.goods, m("gtin", "1234"));   // off: not checked
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW4.ersProposal("1000"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW4.revalProposal("1000", "1010", "INR", false, f.e.user));
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW4.simulateMovement("1000", "X", "1010", f.goods, 1, null, "INR"));
        assertEquals(List.of(), new MmW4Rules.SesServices(f.e.p.records(), f.e.p.config()).validate("mm", "SES", m("companyCode", "1000", "po", f.po.number(), "lines", List.of(m("poLine", 1L, "qty", 1L))), null, f.e.user));
    }

    @Test void gtinIsCheckedWithItsCheckDigitAndMustBeUnique() {
        assertTrue(MmW4Rules.MaterialExtValidator.gtinValid("4006381333931"));
        assertFalse(MmW4Rules.MaterialExtValidator.gtinValid("4006381333932"));
        assertFalse(MmW4Rules.MaterialExtValidator.gtinValid("12345"));
        Fix f = new Fix();
        f.cfg(MmW4.CFG_MATERIAL_EXT, true);
        assertThrows(PlatformException.Invalid.class, () -> f.ref(MmW4.MATERIAL_EXT, f.goods, m("gtin", "4006381333932")));
        assertThrows(PlatformException.Invalid.class, () -> f.ref(MmW4.MATERIAL_EXT, f.goods, m("hsnSac", "99A")));
        assertThrows(PlatformException.Invalid.class, () -> f.ref(MmW4.MATERIAL_EXT, f.goods, m("grossWeightG", 5L, "netWeightG", 9L)));
        f.ref(MmW4.MATERIAL_EXT, f.goods, m("gtin", "4006381333931", "hsnSac", "8471", "grossWeightG", 900L, "netWeightG", 800L));
        String other = f.e.material("Other", "EA");
        assertThrows(PlatformException.Invalid.class, () -> f.ref(MmW4.MATERIAL_EXT, other, m("gtin", "4006381333931")), "already used");
    }

    @Test void serviceLinesMustNameAServiceWithinItsUnitAndLimit() {
        Fix f = new Fix();
        f.cfg(MmW4.CFG_SERVICE_MASTER, true);
        f.ref(MmW4.SERVICE_MASTER, "CONSULT", m("name", "Consulting", "uom", "EA", "maxQtyPerSheet", 10L));
        f.ref(MmW4.SERVICE_MASTER, "HRS", m("name", "Hours", "uom", "HR"));
        var rule = new MmW4Rules.SesServices(f.e.p.records(), f.e.p.config());
        Map<String, Object> h = m("companyCode", "1000", "po", f.po.number());
        assertEquals(1, rule.validate("mm", "SES", with(h, m("poLine", 1L, "qty", 1L)), null, f.e.user).size(), "no service named");
        assertEquals(1, rule.validate("mm", "SES", with(h, m("poLine", 1L, "qty", 1L, "service", "NOPE")), null, f.e.user).size());
        assertEquals(1, rule.validate("mm", "SES", with(h, m("poLine", 1L, "qty", 1L, "service", "HRS")), null, f.e.user).size(), "unit differs");
        assertEquals(1, rule.validate("mm", "SES", with(h, m("poLine", 1L, "qty", 11L, "service", "CONSULT")), null, f.e.user).size(), "limit");
        assertEquals(0, rule.validate("mm", "SES", with(h, m("poLine", 1L, "qty", 10L, "service", "CONSULT")), null, f.e.user).size());
    }

    private static Map<String, Object> with(Map<String, Object> h, Map<String, Object> line) { Map<String, Object> x = new java.util.LinkedHashMap<>(h); x.put("lines", List.of(line)); return x; }

    @Test void evaluatedReceiptSettlementMakesOneDraftPerReceiptAndPostsNothing() {
        Fix f = new Fix();
        f.cfg(MmW4.CFG_ERS, true);
        assertEquals(0, f.e.mmW4.ersProposal("1000").size(), "the vendor has not agreed");
        assertThrows(PlatformException.Invalid.class, () -> f.e.mmW4.ersCreate(f.gr.number(), f.e.user));
        f.ref(MmW4.ERS_VENDOR, f.vendor, m("agreement", "AG-1"));
        List<Map<String, Object>> p = f.e.mmW4.ersProposal("1000");
        assertEquals(1, p.size());
        assertEquals(400_000L, p.get(0).get("net"));
        long ledger = f.e.ledgerNet.getAsLong();
        String inv = f.e.mmW4.ersCreate(f.gr.number(), f.e.user);
        Doc iv = f.e.p.records().of("mm").find(MmDocTypes.IV, inv).orElseThrow();
        assertEquals("DRAFT", iv.status());
        assertEquals("ERS-" + f.gr.number(), Data.str(iv.data(), "invoiceNumber"));
        assertEquals(f.gr.number(), Data.str(iv.data(), "ersSource"));
        assertEquals(ledger, f.e.ledgerNet.getAsLong());
        assertEquals(0, f.e.mmW4.ersProposal("1000").size(), "settled");
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW4.ersCreate(f.gr.number(), f.e.user));
    }

    @Test void revaluationProposalMakesADraftOnly() {
        Fix f = new Fix();
        f.cfg(MmW4.CFG_REVAL_PROPOSAL, true);
        f.cfg(MmW3.CFG_REVAL, true);   // the draft is a revaluation document
        f.ref(MmW4.REVAL_BASIS, f.goods, m("referencePrice", 3_000L, "mode", "LOWER_OF"));
        long ledger = f.e.ledgerNet.getAsLong();
        Map<String, Object> r = f.e.mmW4.revalProposal("1000", "1010", "INR", false, f.e.user);
        assertEquals(1, ((List<?>) r.get("rows")).size());
        assertEquals(null, r.get("draft"));
        f.cfg(MmW4.CFG_REVAL_THRESHOLD_BP, 5_000L);   // 25 percent below: under the 50 percent threshold
        assertEquals(0, ((List<?>) f.e.mmW4.revalProposal("1000", "1010", "INR", false, f.e.user).get("rows")).size());
        f.cfg(MmW4.CFG_REVAL_THRESHOLD_BP, 0L);
        Map<String, Object> made = f.e.mmW4.revalProposal("1000", "1010", "INR", true, f.e.user);
        Doc d = f.e.p.records().of("mm").find(MmW3.REVALUATION, (String) made.get("draft")).orElseThrow();
        assertEquals("DRAFT", d.status());
        assertEquals(ledger, f.e.ledgerNet.getAsLong());
        f.e.refs.update("mm", MmW4.REVAL_BASIS, f.goods, new Change(f.goods, true, m("referencePrice", 5_000L, "mode", "LOWER_OF")), f.e.user);
        assertEquals(0, ((List<?>) f.e.mmW4.revalProposal("1000", "1010", "INR", false, f.e.user).get("rows")).size(), "LOWER_OF never proposes a write-up");
    }

    @Test void movementSimulationAsksFinanceAndMovesNothing() {
        Fix f = new Fix();
        f.cfg(MmW4.CFG_SIMULATE, true);
        f.ref(MmW3.MOVEMENT_TYPE, "SCRAP", m("name", "Scrap", "direction", "ISSUE", "businessEvent", "MM_SCRAP"));
        f.ref(MmW3.MOVEMENT_TYPE, "NOPOST", m("name", "Plain", "direction", "ISSUE"));
        long stock = f.e.stock.available(f.goods, "1010");
        Map<String, Object> r = f.e.mmW4.simulateMovement("1000", "SCRAP", "1010", f.goods, 4_000, null, "INR");
        assertEquals(false, r.get("postable"));
        assertTrue(r.get("problems").toString().contains("MM_SCRAP"));
        f.e.events.mapped.add("MM_SCRAP");
        assertEquals(true, f.e.mmW4.simulateMovement("1000", "SCRAP", "1010", f.goods, 4_000, null, "INR").get("postable"));
        assertEquals(false, f.e.mmW4.simulateMovement("1000", "NOPOST", "1010", f.goods, 1, null, "INR").get("posts"));
        assertEquals(stock, f.e.stock.available(f.goods, "1010"));
        assertEquals(0, f.e.events.posted.size());
        assertNotNull(r.get("valuationClass"));
    }
}
