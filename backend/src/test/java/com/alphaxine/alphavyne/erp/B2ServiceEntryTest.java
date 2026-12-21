package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B2 service entry sheet (acceptance of subcontractor services) over the real services, ledger and cost-centre actuals. 10 hours at 200.00 per hour. */
class B2ServiceEntryTest {
    private static Doc sheet(Wave8ServiceAccrualTest.Fix x, Doc po, long qty, Principal by) {
        return x.e.engine.create("mm", MmB2Types.SES, ErpEnv.m("companyCode", "1000", "plant", "1010", "po", po.number(), "docDate", "2026-10-31", "periodFrom", "2026-10-01", "periodTo", "2026-10-31", "vendorRef", "TS-77", "description", "October consulting", "currency", "INR"),
                List.of(ErpEnv.m("poLine", 1L, "qty", qty)), by);
    }

    @Test void aServiceIsReceivedOnlyAfterASecondPersonAcceptedTheEntrySheet() {
        Wave8ServiceAccrualTest.Fix x = new Wave8ServiceAccrualTest.Fix();
        Doc po = x.po(x.line(10, 20_000, "COST_CENTER", "CC-IT"));
        long ledgerBefore = x.bal("550400");
        // switch off: as before, the receipt posts at once
        x.e.p.config().values.put(MmB2.CFG_SES, true);
        PlatformException.Invalid direct = assertThrows(PlatformException.Invalid.class, () -> x.gr(po, 4, "2026-10-31"));
        assertTrue(direct.errors().toString().contains("accepted service entry sheet"), direct.errors().toString());
        Doc s1 = sheet(x, po, 4, x.e.user);
        assertEquals(80_000L, s1.amount());
        assertThrows(PlatformException.Invalid.class, () -> sheet(x, po, 7, x.e.user), "6 are still open: 4 + 7 exceeds the order");
        x.e.act("mm", MmB2Types.SES, s1.number(), "submit", x.e.user);
        Set<String> few = new HashSet<>(x.e.user.permissions());
        Principal acceptor = new Principal("u-acc", "acceptor", "Acceptor", few, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        PlatformException.Invalid self = assertThrows(PlatformException.Invalid.class, () -> x.e.act("mm", MmB2Types.SES, s1.number(), "accept", x.e.user));
        assertTrue(self.errors().toString().contains("second person"), self.errors().toString());
        assertEquals("ACCEPTED", x.e.act("mm", MmB2Types.SES, s1.number(), "accept", acceptor).status());
        assertThrows(PlatformException.Invalid.class, () -> x.gr(po, 5, "2026-10-31"), "only 4 are accepted");
        x.gr(po, 4, "2026-10-31");
        assertEquals(ledgerBefore - 80_000L * 0 + 80_000L, x.bal("550400"), "expense of 4 x 200.00 booked at the receipt");
        assertEquals(80_000L, x.ccActual());
    }
}
