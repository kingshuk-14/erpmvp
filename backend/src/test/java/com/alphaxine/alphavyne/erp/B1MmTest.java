package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmA1Types;
import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmB1;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmA1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B1 Materials over the real services (in-memory stores): the price check of a purchase-order change document (MM-034). Clock 2026-11-19. */
class B1MmTest {
    @Test void aChangedPriceAwayFromThePriceConditionNeedsThePermissionOnlyWhileTheSwitchIsOn() {
        B1Env e = B1Env.inMemory();
        String v = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        e.create("mm", MmAwardTypes.PRICECOND, m("companyCode", "1000", "vendor", v, "material", steel, "currency", "INR", "unitPrice", 5_000L, "validFrom", "2026-01-01", "validTo", "2027-06-30"), null);
        Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", v, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", steel, "qty", 10L, "uom", "KG", "unitPrice", 5_000L)));
        e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
        e.p.config().values.put(MmA1Config.AMEND_ENABLED, true);
        Set<String> few = new HashSet<>(e.user.permissions());
        few.remove("mm.po.price_override");
        Principal clerk = new Principal("u-clerk", "clerk", "Clerk", few, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        java.util.function.BiFunction<Long, Principal, Doc> change = (price, by) -> e.engine.create("mm", MmA1Types.POCHANGE, m("po", po.number(), "reason", "Price renegotiated (test)"), List.of(m("lineNo", 1L, "unitPrice", price)), by);
        assertNotNull(change.apply(4_000L, clerk), "switch off: as in A1");
        e.p.config().values.put(MmB1.CFG_CHANGE_PRICE_CHECK, true);
        PlatformException.Invalid no = assertThrows(PlatformException.Invalid.class, () -> change.apply(4_100L, clerk));
        assertTrue(no.errors().get(0).contains("mm.po.price_override"), no.errors().toString());
        assertNotNull(change.apply(4_200L, e.user), "the buyer holds the permission");
    }
}
