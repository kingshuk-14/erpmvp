package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLM-002 governed EBOM to MBOM transformation and PLM-008 standard parts library. */
class PlmMbomTest {
    final ErpEnv e = ErpEnv.inMemory();
    final String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA"), b = e.material("Seal", "EA"), c = e.material("Bolt M6", "EA"), c2 = e.material("Bolt M6 stainless", "EA");
    final Principal rev1 = other("reviewer1"), rev2 = other("reviewer2"), rev3 = other("reviewer3");

    Principal other(String name) { return new Principal("u-" + name, name, name, e.user.permissions(), e.user.scopes()); }

    Doc ebom(String family) {
        Map<String, Object> h = ErpEnv.m("material", fg, "plant", "1010", "version", "E1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA", "bomType", "EBOM");
        if (family != null) h.put("family", family);
        Doc d = e.create("plm", PlmDocTypes.BOM, h, List.of(ErpEnv.m("component", a, "qty", 1L, "uom", "EA"), ErpEnv.m("component", b, "qty", 2L, "uom", "EA"), ErpEnv.m("component", c, "qty", 4L, "uom", "EA")));
        return e.act("plm", PlmDocTypes.BOM, d.number(), "release", e.user);
    }

    Doc xform(Doc eb) {
        Doc x = e.create("plm", PlmDocTypes.MBOMXFORM, ErpEnv.m("ebom", eb.number(), "targetPlant", "2020", "mbomVersion", "M1", "validFrom", "2026-02-01"), List.of());
        return e.engine.transition("plm", PlmDocTypes.MBOMXFORM, x.number(), "generate", Map.of(), e.user);
    }

    @Test void deviationsNeedReasonsAndEveryGateMustPassInOrderByDifferentReviewers() {
        Doc eb = ebom("PUMPS");
        Doc x = xform(eb);
        assertEquals(3, Data.lines(x.data()).size());
        assertTrue(((List<?>) x.data().get("deviations")).isEmpty());
        // plant change: qty of the seal up, bolt replaced by the stainless one, housing left out
        List<Map<String, Object>> lines = List.of(ErpEnv.m("component", b, "qty", 3L, "uom", "EA", "reason", "extra spare seal for the assembly line"), ErpEnv.m("component", c2, "qty", 4L, "uom", "EA"));
        Doc edit = e.engine.update("plm", PlmDocTypes.MBOMXFORM, x.number(), ErpEnv.m("ebom", eb.number(), "targetPlant", "2020", "mbomVersion", "M1", "validFrom", "2026-02-01"), lines, x.version(), e.user);
        List<Map<String, Object>> dev = (List<Map<String, Object>>) edit.data().get("deviations");
        assertEquals(List.of("CHANGED", "ADDED", "REMOVED", "REMOVED"), dev.stream().map(d -> (String) d.get("type")).toList());
        String n = x.number();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "submit", Map.of(), e.user), "added and removed components have no reason");
        edit = e.engine.update("plm", PlmDocTypes.MBOMXFORM, n, ErpEnv.m("ebom", eb.number(), "targetPlant", "2020", "mbomVersion", "M1", "validFrom", "2026-02-01", "removalNote", "plant buys the housing pre-assembled"),
                List.of(ErpEnv.m("component", b, "qty", 3L, "uom", "EA", "reason", "extra spare seal"), ErpEnv.m("component", c2, "qty", 4L, "uom", "EA", "reason", "stainless in this plant")), edit.version(), e.user);
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "submit", Map.of(), e.user);
        assertEquals("IN_REVIEW", e.engine.get("plm", PlmDocTypes.MBOMXFORM, n, e.user).status());
        assertEquals(3, ((List<?>) e.engine.get("plm", PlmDocTypes.MBOMXFORM, n, e.user).data().get("gates")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "ENGINEERING"), e.user), "the preparer cannot review");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "MANUFACTURING"), rev1), "gates run in order");
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "ENGINEERING", "comment", "ok"), rev1);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "MANUFACTURING"), rev1), "one reviewer per gate");
        assertThrows(PlatformException.Invalid.class, () -> e.plmFlows.publishMbom(n, e.user), "gates still pending");
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "MANUFACTURING"), rev2);
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", "QUALITY"), rev3);
        Doc pub = e.plmFlows.publishMbom(n, e.user);
        assertEquals("PUBLISHED", pub.status());
        Doc mbom = e.engine.get("plm", PlmDocTypes.BOM, (String) pub.data().get("mbom"), e.user);
        assertEquals("MBOM", mbom.data().get("bomType"));
        assertEquals("2020", mbom.data().get("plant"));
        assertEquals(2, Data.lines(mbom.data()).size());
        // the manufacturing BOM now releases and planning sees it; the EBOM never shows up as a planning BOM
        assertTrue(e.plm.releasedBom(fg, "1010", LocalDate.parse("2026-06-01")).isEmpty(), "an EBOM is not a planning BOM");
        e.act("plm", PlmDocTypes.BOM, mbom.number(), "release", e.user);
        assertEquals(2, e.plm.releasedBom(fg, "2020", LocalDate.parse("2026-06-01")).orElseThrow().components().size());
    }

    @Test void aGateRejectionSendsItBackAndAnMbomCannotBeReleasedWithoutThePublishedTransformation() {
        Doc eb = ebom(null);
        Doc x = xform(eb);
        String n = x.number();
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "submit", Map.of(), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "reject_gate", Map.of("gate", "ENGINEERING"), rev1), "a rejection needs a comment");
        Doc back = e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "reject_gate", Map.of("gate", "ENGINEERING", "comment", "scrap values wrong"), rev1);
        assertEquals("DRAFT", back.status());
        assertEquals("scrap values wrong", ((Map<?, ?>) back.data().get("lastRejection")).get("comment"));
        // a BOM claiming to be an MBOM with no (or an unpublished) transformation is refused at release
        Doc rogue = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "3030", "version", "R", "validFrom", "2026-02-01", "baseQty", 1L, "uom", "EA", "bomType", "MBOM"), List.of(ErpEnv.m("component", a, "qty", 1L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.BOM, rogue.number(), "release", e.user));
        Doc rogue2 = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "3030", "version", "R2", "validFrom", "2026-02-01", "baseQty", 1L, "uom", "EA", "bomType", "MBOM", "transformation", n), List.of(ErpEnv.m("component", a, "qty", 1L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.BOM, rogue2.number(), "release", e.user), "the transformation is not published");
        e.p.config().values.put(PlmConfigKeys.MBOM_REQUIRE_PUBLISHED, false);
        assertEquals("RELEASED", e.act("plm", PlmDocTypes.BOM, rogue.number(), "release", e.user).status(), "the rule is configuration");
        // an EBOM that changed after submission blocks publication
        e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "submit", Map.of(), e.user);
        for (var g : List.of(List.of("ENGINEERING", rev1), List.of("MANUFACTURING", rev2), List.of("QUALITY", rev3))) e.engine.transition("plm", PlmDocTypes.MBOMXFORM, n, "approve_gate", Map.of("gate", g.get(0)), (Principal) g.get(1));
        Doc eb2 = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "E2", "validFrom", "2026-03-01", "baseQty", 1L, "uom", "EA", "bomType", "EBOM"), List.of(ErpEnv.m("component", a, "qty", 9L, "uom", "EA")));
        e.act("plm", PlmDocTypes.BOM, eb2.number(), "release", e.user);   // supersedes E1: it is no longer released
        assertThrows(PlatformException.Invalid.class, () -> e.plmFlows.publishMbom(n, e.user));
    }

    @Test void standardPartLibraryAppliesToBomsAndFamilies() {
        Doc sp = e.create("plm", PlmDocTypes.STDPART, ErpEnv.m("description", "Hex bolt M6x20 (test)", "material", c, "category", "FASTENER", "standard", "ISO 4762 M6x20", "families", "PUMPS,VALVES"), List.of());
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.STDPART, ErpEnv.m("description", "dup", "material", c, "category", "FASTENER"), List.of()), "one library record per material");
        Doc sp2 = e.create("plm", PlmDocTypes.STDPART, ErpEnv.m("description", "Hex bolt M6x20 A4 (test)", "material", c2, "category", "FASTENER"), List.of());
        Doc fixDraft = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA", "family", "PUMPS"), List.of(ErpEnv.m("component", c, "qty", 4L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.BOM, fixDraft.number(), "release", e.user), "the part is not approved yet");
        e.act("plm", PlmDocTypes.STDPART, sp.number(), "approve", e.approver);
        e.act("plm", PlmDocTypes.STDPART, sp2.number(), "approve", e.approver);
        assertEquals("RELEASED", e.act("plm", PlmDocTypes.BOM, fixDraft.number(), "release", e.user).status());
        Doc other = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", a, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA", "family", "PRESSES"), List.of(ErpEnv.m("component", c, "qty", 1L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.BOM, other.number(), "release", e.user), "limited to PUMPS and VALVES");
        Map<String, Object> use = e.plmDepth.stdParts.usage(e.engine.get("plm", PlmDocTypes.STDPART, sp.number(), e.user));
        assertEquals(2L, use.get("bomCount"));
        assertEquals(List.of("PUMPS", "VALVES"), use.get("permittedFamilies"));
        // deprecate with a replacement: BOMs that use the old part can no longer be released; the library names the replacement
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.STDPART, sp.number(), "deprecate", Map.of("reason", "corrosion", "replacement", sp.number()), e.approver), "not itself");
        Doc dep = e.engine.transition("plm", PlmDocTypes.STDPART, sp.number(), "deprecate", Map.of("reason", "corrosion", "replacement", sp2.number()), e.approver);
        assertEquals("DEPRECATED", dep.status());
        assertEquals(c2, dep.data().get("replacement"));
        Doc v2 = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "2", "validFrom", "2026-06-01", "baseQty", 1L, "uom", "EA", "family", "PUMPS"), List.of(ErpEnv.m("component", c, "qty", 4L, "uom", "EA")));
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.BOM, v2.number(), "release", e.user));
        assertTrue(ex.getMessage().contains(c2) || ex.errors().toString().contains(c2), "names the replacement material");
        e.p.config().values.put(PlmConfigKeys.STD_BLOCK_DEPRECATED, false);
        assertEquals("RELEASED", e.act("plm", PlmDocTypes.BOM, v2.number(), "release", e.user).status());
    }
}
