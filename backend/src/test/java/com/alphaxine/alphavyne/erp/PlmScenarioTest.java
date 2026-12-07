package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Product master over the real services (in-memory stores): BOM and routing versions, supersession, change control, cycle check, where-used and impact. */
class PlmScenarioTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA"), b = e.material("Seal", "EA");

        Fix() {
            e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (test)", "plant", "1010", "costCentre", "CC-ASM")), e.user);
        }

        Doc bom(String version, String from, Object... comps) {
            java.util.ArrayList<Map<String, Object>> lines = new java.util.ArrayList<>();
            for (int i = 0; i < comps.length; i += 2) lines.add(ErpEnv.m("component", comps[i], "qty", comps[i + 1], "uom", "EA"));
            return e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", version, "validFrom", from, "baseQty", 1L, "uom", "EA"), lines);
        }
    }

    @Test void bomVersionsAreReleasedInOrderAndThePreviousOneBecomesObsolete() {
        Fix f = new Fix();
        Doc v1 = f.bom("1", "2026-01-01", f.a, 2L, f.b, 1L);
        assertEquals(2000L, Data.lng(Data.lines(v1.data()).get(0), "qtyMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.bom("x", "2026-01-01", f.fg, 1L), "a product cannot contain itself");
        assertThrows(PlatformException.Invalid.class, () -> f.bom("x", "2026-01-01", f.a, 1L, f.a, 2L));
        assertTrue(f.e.plm.releasedBom(f.fg, "1010", LocalDate.parse("2026-06-01")).isEmpty(), "a draft is not usable");
        f.e.act("plm", PlmDocTypes.BOM, v1.number(), "release", f.e.user);
        assertEquals(2, f.e.plm.releasedBom(f.fg, "1010", LocalDate.parse("2026-06-01")).orElseThrow().components().size());
        Doc v2 = f.bom("2", "2026-07-01", f.a, 3L, f.b, 1L);
        Doc stale = f.bom("3", "2026-01-01", f.a, 1L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.BOM, stale.number(), "release", f.e.user), "not later than the released version");
        f.e.act("plm", PlmDocTypes.BOM, v2.number(), "release", f.e.user);
        assertEquals("OBSOLETE", f.e.engine.get("plm", PlmDocTypes.BOM, v1.number(), f.e.user).status());
        assertEquals("2026-06-30", f.e.engine.get("plm", PlmDocTypes.BOM, v1.number(), f.e.user).data().get("validTo"));
        assertEquals(2000L, f.e.plm.releasedBom(f.fg, "1010", LocalDate.parse("2026-06-30")).orElseThrow().components().get(0).qtyMilli(), "history stays answerable");
        assertEquals(3000L, f.e.plm.releasedBom(f.fg, "1010", LocalDate.parse("2026-07-01")).orElseThrow().components().get(0).qtyMilli());
        assertEquals(3, f.e.plm.whereUsed(f.a).size(), "v1, v2 and the draft");
    }

    @Test void releasingThroughAnApprovedChangeWhenConfigured() {
        Fix f = new Fix();
        f.e.p.config().values.put(PlmConfigKeys.REQUIRE_CHANGE, true);
        Doc v1 = f.bom("1", "2026-01-01", f.a, 2L);
        f.e.act("plm", PlmDocTypes.BOM, v1.number(), "release", f.e.user);   // the first version needs no change
        Doc v2 = f.bom("2", "2026-07-01", f.a, 4L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.BOM, v2.number(), "release", f.e.user)).getMessage().contains("approved engineering change"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.CHANGE, ErpEnv.m("title", "Stronger housing", "material", f.fg, "plant", "1010", "reason", "failures"), null), "a change names its target");
        Doc ch = f.e.create("plm", PlmDocTypes.CHANGE, ErpEnv.m("title", "Stronger housing", "material", f.fg, "plant", "1010", "reason", "field failures (demo)", "targetBom", v2.number()), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.plmFlows.implement(ch.number(), f.e.user), "not approved yet");
        f.e.act("plm", PlmDocTypes.CHANGE, ch.number(), "submit", f.e.user);
        Map<String, Object> imp = f.e.plmFlows.impact(ch.number(), f.e.user);
        assertEquals(5, ((List<?>) imp.get("sections")).size(), "planned orders, production orders, inspection plans, requisitions and purchase orders");
        assertTrue(((List<?>) imp.get("materialsChecked")).contains(f.a));
        f.e.chain("plm.CHANGE", "workflow.approval.level1");
        assertEquals("SUBMITTED", f.e.engine.get("plm", PlmDocTypes.CHANGE, ch.number(), f.e.user).status());
        assertEquals("IN_APPROVAL", f.e.act("plm", PlmDocTypes.CHANGE, ch.number(), "approve", f.e.user).status());
        assertEquals("APPROVED", f.e.approve("plm", PlmDocTypes.CHANGE, ch.number()).status());
        assertEquals("IMPLEMENTED", f.e.plmFlows.implement(ch.number(), f.e.user).status());
        assertEquals("RELEASED", f.e.engine.get("plm", PlmDocTypes.BOM, v2.number(), f.e.user).status());
        assertEquals("OBSOLETE", f.e.engine.get("plm", PlmDocTypes.BOM, v1.number(), f.e.user).status());
    }

    @Test void aCycleThroughReleasedBomsIsRefusedAndRoutingsCarryWorkCentreCostCentres() {
        Fix f = new Fix();
        Doc v1 = f.bom("1", "2026-01-01", f.a, 1L);
        f.e.act("plm", PlmDocTypes.BOM, v1.number(), "release", f.e.user);
        Doc aBom = f.e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", f.a, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA"), List.of(ErpEnv.m("component", f.fg, "qty", 1L, "uom", "EA")));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.BOM, aBom.number(), "release", f.e.user)).getMessage().contains("cycle"));
        Doc rt = f.e.create("plm", PlmDocTypes.ROUTING, ErpEnv.m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"),
                List.of(ErpEnv.m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", "2.5"), ErpEnv.m("operation", 20L, "workCentre", "WC1", "description", "Test", "runMinutes", 1L)));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.ROUTING, ErpEnv.m("material", f.fg, "plant", "1010", "version", "9", "validFrom", "2026-01-01"), List.of(ErpEnv.m("operation", 10L, "workCentre", "NOPE", "description", "x", "runMinutes", 1L))));
        f.e.act("plm", PlmDocTypes.ROUTING, rt.number(), "release", f.e.user);
        var r = f.e.plm.releasedRouting(f.fg, "1010", LocalDate.parse("2026-11-19")).orElseThrow();
        assertEquals(2, r.operations().size());
        assertEquals("CC-ASM", r.operations().get(0).costCentre());
        assertEquals(2500L, r.operations().get(0).runMinutesMilli());
        assertEquals(30_000L, r.operations().get(0).setupMinutesMilli());
        assertFalse(f.e.plm.releasedRouting(f.a, "1010", LocalDate.parse("2026-11-19")).isPresent());
    }
}
