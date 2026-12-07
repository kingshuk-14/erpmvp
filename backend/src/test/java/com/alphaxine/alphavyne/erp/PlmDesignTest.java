package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLM-003 (change request, effectivity by serial and lot, impact over requisitions) and PLM-004 (design-freeze baselines, comparison, variant configuration) over the real services. The fixture product has BOM version 1 (20 Housing and 10 Seal per 10 pumps) and a routing. */
class PlmDesignTest {
    private static Doc bom(PpScenarioTest.Fix f, String version, String from, Object... comps) {
        java.util.ArrayList<Map<String, Object>> lines = new java.util.ArrayList<>();
        for (int i = 0; i < comps.length; i += 2) lines.add(ErpEnv.m("component", comps[i], "qty", comps[i + 1], "uom", "EA"));
        return f.e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", f.fg, "plant", "1010", "version", version, "validFrom", from, "baseQty", 10L, "uom", "EA"), lines);
    }

    private static Doc change(PpScenarioTest.Fix f, String title, String targetBom, Object... extra) {
        Map<String, Object> h = ErpEnv.m("title", title, "material", f.fg, "plant", "1010", "reason", "test (demo)", "targetBom", targetBom);
        for (int i = 0; i < extra.length; i += 2) h.put((String) extra[i], extra[i + 1]);
        return f.e.create("plm", PlmDocTypes.CHANGE, h, null);
    }

    /** Submit, approve through a one-step chain, implement (which releases the target BOM). */
    private static Doc implement(PpScenarioTest.Fix f, Doc ch) {
        f.e.act("plm", PlmDocTypes.CHANGE, ch.number(), "submit", f.e.user);
        f.e.act("plm", PlmDocTypes.CHANGE, ch.number(), "approve", f.e.user);
        f.e.approve("plm", PlmDocTypes.CHANGE, ch.number());
        return f.e.plmFlows.implement(ch.number(), f.e.user);
    }

    private static PpScenarioTest.Fix fixture() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.chain("plm.CHANGE", "workflow.approval.level1");
        return f;
    }

    @Test void aRequestBecomesAChangeThatNeedsATargetBeforeItIsSubmitted() {
        PpScenarioTest.Fix f = fixture();
        Doc cr = f.e.create("plm", PlmDocTypes.CHANGEREQ, ErpEnv.m("title", "Housing cracks (demo)", "material", f.fg, "plant", "1010", "reason", "Field failures", "priority", "HIGH"), null);
        assertEquals(f.e.user.username(), cr.data().get("requestedBy"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.plmDesign.convertRequest(cr.number(), f.e.user), "only an accepted request converts");
        f.e.act("plm", PlmDocTypes.CHANGEREQ, cr.number(), "submit", f.e.user);
        f.e.act("plm", PlmDocTypes.CHANGEREQ, cr.number(), "accept", f.e.user);
        Doc ch = f.e.plmDesign.convertRequest(cr.number(), f.e.user);
        assertEquals(cr.number(), ch.data().get("request"));
        Doc back = f.e.engine.get("plm", PlmDocTypes.CHANGEREQ, cr.number(), f.e.user);
        assertEquals("CONVERTED", back.status()); assertEquals(ch.number(), back.data().get("change"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.CHANGE, ch.number(), "submit", f.e.user)).getMessage().contains("before submitting"));
        Doc v2 = bom(f, "2", "2026-07-01", f.a, 30L);
        f.e.engine.update("plm", PlmDocTypes.CHANGE, ch.number(), ErpEnv.m("title", Data.str(ch.data(), "title"), "material", f.fg, "plant", "1010", "reason", "Field failures", "request", cr.number(), "targetBom", v2.number()), null, ch.version(), f.e.user);
        assertEquals("IMPLEMENTED", implement(f, f.e.engine.get("plm", PlmDocTypes.CHANGE, ch.number(), f.e.user)).status());
        // when configured, a change must come from an accepted request
        f.e.p.config().values.put(PlmConfigKeys.REQUIRE_REQUEST, true);
        Doc v3 = bom(f, "3", "2026-09-01", f.a, 31L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> change(f, "No request", v3.number())).getMessage().contains("accepted engineering change request"));
        assertEquals("DRAFT", change(f, "With request", v3.number(), "request", cr.number()).status(), "a converted request still counts");
    }

    @Test void impactAnalysisAlsoCoversOpenRequisitionsAndPurchaseOrders() {
        PpScenarioTest.Fix f = fixture();
        Doc pr = f.e.create("mm", MmDocTypes.PR, ErpEnv.m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR", "requester", "t"), List.of(ErpEnv.m("material", f.a, "qty", 5L, "uom", "EA", "requiredDate", "2026-12-01")));
        Doc v2 = bom(f, "2", "2026-07-01", f.a, 30L);
        Doc ch = change(f, "Housing", v2.number());
        Map<String, Object> imp = f.e.plmFlows.impact(ch.number(), f.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> sections = (List<Map<String, Object>>) imp.get("sections");
        Map<String, Object> reqs = sections.stream().filter(s -> "Open purchase requisitions".equals(s.get("title"))).findFirst().orElseThrow();
        assertEquals(1, ((List<?>) reqs.get("rows")).size());
        assertEquals(pr.number(), ((Map<?, ?>) ((List<?>) reqs.get("rows")).get(0)).get("number"));
    }

    @Test void aChangeIsEffectiveByDateSerialRangeOrLotAndEachUnitGetsItsOwnBom() {
        PpScenarioTest.Fix f = fixture();
        Doc v2 = bom(f, "2", "2026-07-01", f.a, 30L, f.b, 10L), v3 = bom(f, "3", "2026-09-01", f.a, 30L, f.b, 20L);
        assertThrows(PlatformException.Invalid.class, () -> change(f, "Serial without a start", v2.number(), "effectivityType", "SERIAL"));
        assertThrows(PlatformException.Invalid.class, () -> change(f, "Lot without lots", v2.number(), "effectivityType", "LOT"));
        Doc c1 = implement(f, change(f, "From serial 1000", v2.number(), "effectivityType", "SERIAL", "effectiveFrom", "1000"));
        Doc c2 = implement(f, change(f, "Lot 9", v3.number(), "effectivityType", "LOT", "effectiveLots", "LOT-8, LOT-9"));
        LocalDate d = LocalDate.parse("2026-11-19");
        Map<String, Object> early = f.e.plmDesign.bomFor(f.fg, "1010", "999", "L1", d);
        assertEquals("1", early.get("version"), "serial 999 is before the change and keeps the version it replaced");
        assertEquals(null, early.get("change"));
        Map<String, Object> late = f.e.plmDesign.bomFor(f.fg, "1010", "1000", "L1", d);
        assertEquals("2", late.get("version")); assertEquals(c1.number(), late.get("change"));
        assertEquals("2", f.e.plmDesign.bomFor(f.fg, "1010", "1500", null, d).get("version"));
        Map<String, Object> lot = f.e.plmDesign.bomFor(f.fg, "1010", "1200", "lot-9", d);
        assertEquals("3", lot.get("version"), "the lot change is the later one and covers lot 9 (case-insensitive)");
        assertEquals(c2.number(), lot.get("change"));
        assertEquals("1", f.e.plmDesign.bomFor(f.fg, "1010", null, null, d).get("version"), "without a serial number no serial-effective change applies");
        assertTrue(String.valueOf(f.e.plmDesign.bomFor(f.fg, "1010", "5", null, d).get("reason")).contains("No implemented change covers"));
        // numeric serials compare as numbers, not text
        assertEquals("2", f.e.plmDesign.bomFor(f.fg, "1010", "10000", null, d).get("version"), "10000 is greater than 1000");
        assertEquals("1", f.e.plmDesign.bomFor(f.fg, "1010", "0999", null, d).get("version"));
        // a product with no change gets the BOM valid on the date
        PpScenarioTest.Fix g = fixture();
        assertEquals("1", g.e.plmDesign.bomFor(g.fg, "1010", "1", null, d).get("version"));
        assertThrows(PlatformException.NotFound.class, () -> g.e.plmDesign.bomFor(g.fg, "1010", "1", null, LocalDate.parse("2020-01-01")));
    }

    @Test void aFrozenBaselineNeedsAnApprovedChangeToBeReleasedAgainAndIsComparable() {
        PpScenarioTest.Fix f = fixture();
        Doc bl1 = f.e.create("plm", PlmDocTypes.BASELINE, ErpEnv.m("title", "Design freeze 1 (demo)", "material", f.fg, "plant", "1010"), null);
        assertEquals("FROZEN", bl1.status());
        @SuppressWarnings("unchecked") Map<String, Object> snap = (Map<String, Object>) bl1.data().get("snapshot");
        assertTrue(snap.containsKey("bom") && snap.containsKey("routing"), "BOM and routing are in the snapshot");
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("plm", PlmDocTypes.BASELINE, ErpEnv.m("title", "again", "material", f.fg, "plant", "1010"), null), "one frozen baseline per product");
        String c = f.e.material("Gasket", "EA");
        Doc v2 = bom(f, "2", "2026-11-20", f.a, 30L, c, 4L);
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.BOM, v2.number(), "release", f.e.user));
        assertTrue(e.getMessage().contains("frozen by baseline " + bl1.number()), e.getMessage());
        Doc other = bom(f, "9", "2026-11-21", f.a, 31L);
        Doc ch = change(f, "Heavier housing", v2.number());
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.BOM, other.number(), "release", f.e.user), "an approved change must name this very BOM");
        implement(f, ch);
        Doc old = f.e.engine.get("plm", PlmDocTypes.BASELINE, bl1.number(), f.e.user);
        assertEquals("SUPERSEDED", old.status()); assertEquals(ch.number(), old.data().get("supersededBy"));
        Doc bl2 = f.e.create("plm", PlmDocTypes.BASELINE, ErpEnv.m("title", "Design freeze 2 (demo)", "material", f.fg, "plant", "1010"), null);
        Map<String, Object> diff = f.e.plmDesign.compare(bl1.number(), bl2.number(), f.e.user);
        assertEquals(false, diff.get("identical"));
        assertEquals(1, ((List<?>) diff.get("componentsChanged")).size(), "housing 20 -> 30");
        assertEquals(1, ((List<?>) diff.get("componentsAdded")).size(), "the gasket");
        assertEquals(1, ((List<?>) diff.get("componentsRemoved")).size(), "the seal");
        assertEquals(true, f.e.plmDesign.compare(bl2.number(), "CURRENT", f.e.user).get("identical"), "nothing changed since the second freeze");
        assertEquals(false, f.e.plmDesign.compare(bl1.number(), null, f.e.user).get("identical"), "the first baseline differs from what is released now");
        // lifting the freeze (with a reason) lets the next version through without a change
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("plm", PlmDocTypes.BASELINE, bl2.number(), "thaw", Map.of(), f.e.user));
        assertEquals("THAWED", f.e.engine.transition("plm", PlmDocTypes.BASELINE, bl2.number(), "thaw", Map.of("reason", "Prototype phase again"), f.e.user).status());
        Doc v3 = bom(f, "3", "2026-11-22", f.a, 32L);
        assertEquals("RELEASED", f.e.act("plm", PlmDocTypes.BOM, v3.number(), "release", f.e.user).status());
        // a product without a released BOM cannot be frozen
        String none = f.e.material("Nothing", "EA");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.BASELINE, ErpEnv.m("title", "x", "material", none, "plant", "1010"), null));
        // the freeze rule can be switched off
        Doc bl3 = f.e.create("plm", PlmDocTypes.BASELINE, ErpEnv.m("title", "Design freeze 3 (demo)", "material", f.fg, "plant", "1010"), null);
        f.e.p.config().values.put(PlmConfigKeys.FREEZE_REQUIRES_CHANGE, false);
        Doc v4 = bom(f, "4", "2026-11-23", f.a, 33L);
        assertEquals("RELEASED", f.e.act("plm", PlmDocTypes.BOM, v4.number(), "release", f.e.user).status());
        assertEquals("FROZEN", f.e.engine.get("plm", PlmDocTypes.BASELINE, bl3.number(), f.e.user).status());
    }

    @Test void aProductFamilyIsConfiguredIntoADraftVariantBom() {
        PpScenarioTest.Fix f = fixture();
        String c = f.e.material("Seal 110V", "EA"), d = f.e.material("Heavy bracket", "EA"), variant = f.e.material("Pump 110V standard", "EA");
        List<Map<String, Object>> options = List.of(
                ErpEnv.m("characteristic", "Voltage", "value", "230V", "action", "NONE"),
                ErpEnv.m("characteristic", "Voltage", "value", "110V", "action", "REPLACE", "replaces", f.b, "component", c),
                ErpEnv.m("characteristic", "Housing", "value", "Standard", "action", "NONE"),
                ErpEnv.m("characteristic", "Housing", "value", "Heavy", "action", "ADD", "component", d, "qty", 5L, "uom", "EA"),
                ErpEnv.m("characteristic", "Voltage", "value", "110V", "action", "EXCLUDE", "otherCharacteristic", "Housing", "otherValue", "Heavy"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.VARFAMILY, ErpEnv.m("title", "bad", "baseMaterial", f.fg, "plant", "1010"), List.of(ErpEnv.m("characteristic", "X", "value", "1", "action", "ADD"))), "ADD needs a component and a quantity");
        Doc fam = f.e.create("plm", PlmDocTypes.VARFAMILY, ErpEnv.m("title", "Pump family (demo)", "baseMaterial", f.fg, "plant", "1010"), options);
        assertThrows(PlatformException.Conflict.class, () -> f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "230V", "Housing", "Standard"), LocalDate.parse("2026-11-19"), f.e.user), "not active yet");
        f.e.act("plm", PlmDocTypes.VARFAMILY, fam.number(), "activate", f.e.user);
        @SuppressWarnings("unchecked") Map<String, List<String>> opts = (Map<String, List<String>>) f.e.plmDesign.options(fam.number(), f.e.user).get("options");
        assertEquals(List.of("230V", "110V"), opts.get("Voltage"));
        LocalDate on = LocalDate.parse("2026-11-19");
        @SuppressWarnings("unchecked") List<Map<String, Object>> comps = (List<Map<String, Object>>) f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "110V", "Housing", "Standard"), on, f.e.user).get("components");
        assertEquals(List.of(f.a, c), comps.stream().map(x -> (String) x.get("component")).toList(), "the seal is replaced by the 110 V seal at the same quantity");
        assertEquals(10L, Data.lng(comps.get(1), "qty"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> heavy = (List<Map<String, Object>>) f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "230V", "Housing", "Heavy"), on, f.e.user).get("components");
        assertEquals(3, heavy.size()); assertEquals(d, heavy.get(2).get("component"));
        PlatformException bad = assertThrows(PlatformException.Invalid.class, () -> f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "110V", "Housing", "Heavy"), on, f.e.user));
        assertTrue(bad.getMessage().contains("cannot be combined"), bad.getMessage());
        assertThrows(PlatformException.Invalid.class, () -> f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "230V"), on, f.e.user), "every characteristic needs an option");
        assertThrows(PlatformException.Invalid.class, () -> f.e.plmDesign.resolve(fam.number(), Map.of("Voltage", "12V", "Housing", "Standard"), on, f.e.user), "12 V is not an option");
        Doc vb = f.e.plmDesign.createVariantBom(fam.number(), Map.of("Voltage", "110V", "Housing", "Standard"), variant, "V110", "2026-11-20", f.e.user);
        assertEquals("DRAFT", vb.status()); assertEquals(fam.number(), vb.data().get("family")); assertEquals(variant, vb.data().get("material"));
        assertEquals(2, Data.lines(vb.data()).size());
        assertEquals(1, f.e.plmDesign.variants(fam.number()).size());
        assertFalse(f.e.plmDesign.variants(fam.number()).get(0).get("note").toString().isBlank());
    }
}
