package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-011: copy a hierarchy and change many nodes at once, with the checks of a hierarchy saved by hand. */
class CoHierarchyCopyW3Test {
    @Test void aHierarchyIsCopiedAndChangedInOneStepAndNothingInvalidIsSaved() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.p.org().getClass();   // cost centres come from the in-memory organisation
        Doc h = e.create("co", CoDocTypes.HIERARCHY, m("name", "Standard", "hierarchyKind", "PROFIT_CENTRE"), List.of(m("node", "ROOT", "name", "Group"), m("node", "N1", "name", "North", "parent", "ROOT"), m("node", "N2", "name", "South", "parent", "ROOT"), m("node", "L1", "name", "Leaf", "parent", "N1", "member", "PC-1")));
        Doc c = e.hierCopy.copy(h.number(), "Next year", "tester");
        assertEquals(4, Data.lines(c.data()).size());
        assertEquals(h.number(), Data.str(c.data(), "copiedFrom"));
        Map<String, Object> r = e.hierCopy.massChange(c.number(), "PC-1", "PC-2", "N1", "N2", "tester");
        assertEquals(1L, Data.lng(r, "changed"), "the leaf matches both the member and the parent: one node changed");
        Doc after = e.engine.get("co", CoDocTypes.HIERARCHY, c.number(), e.user);
        assertEquals("PC-2", Data.str(Data.lines(after.data()).get(3), "member"));
        assertEquals("N2", Data.str(Data.lines(after.data()).get(3), "parent"));
        assertEquals("PC-1", Data.str(Data.lines(e.engine.get("co", CoDocTypes.HIERARCHY, h.number(), e.user).data()).get(3), "member"), "the source is untouched");
        assertThrows(PlatformException.Invalid.class, () -> e.hierCopy.massChange(c.number(), "NOPE", "PC-9", null, null, "tester"), "nothing matches");
        assertThrows(PlatformException.Invalid.class, () -> e.hierCopy.massChange(c.number(), null, null, "N2", "MISSING", "tester"), "parent must exist");
        assertEquals("N2", Data.str(Data.lines(e.engine.get("co", CoDocTypes.HIERARCHY, c.number(), e.user).data()).get(3), "parent"), "refused change leaves the hierarchy as it was");
        assertThrows(PlatformException.Invalid.class, () -> e.hierCopy.copy(h.number(), " ", "tester"));
    }
}
