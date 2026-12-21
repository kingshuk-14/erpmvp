package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.app.PsServiceEntryBooker;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW2;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Integration of wave 2: an approved Projects service entry sheet (PS-051) is booked by Materials as a posted goods receipt on a SERVICE order line, behind {@code mm.ps_ses.booking_enabled}; otherwise it stays approved. */
class IntegrationServiceEntryW2Test {
    static final class Fix {
        final FinCoW2Env e = FinCoW2Env.inMemory();
        final String vendor = e.partner("VENDOR"), svc = e.material("Consulting day", "EA"), customer = e.partner("CUSTOMER");
        final Principal approver;
        Doc prj, po;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "sales.user")), e.user);
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-IT", true, Map.of("name", "IT", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            Doc p = e.create("ps", PsDocTypes.PROJECT, m("name", "Rollout", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one", "customer", customer),
                    List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", 100_000_000L)));
            prj = e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
            e.p.config().values.put("mm.service_accrual_enabled", true);
            e.p.config().values.put(PsW2.CFG_SES_ENABLED, true);
            Doc o = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", svc, "qty", 20L, "uom", "EA", "unitPrice", 800_000L, "lineKind", "SERVICE", "serviceType", "SOFTWARE", "costObjectType", "COST_CENTER", "costObject", "CC-IT")));
            po = e.act("mm", MmDocTypes.PO, o.number(), "release", e.user);
            approver = new Principal("u-approver", "approver", "approver", java.util.Set.of("ps.pses.read", "ps.pses.approve", "ps.pses.book"), e.user.scopes());
            e.sesBookers.add(new PsServiceEntryBooker(() -> e.engine, e.p.records(), e.p.config(), e.p.clock()));
        }

        Doc approvedSheet(long qtyMilli, long price) {
            Doc s = e.create("ps", PsW2.SES, m("companyCode", "1000", "project", prj.number(), "wbs", "1.1", "purchaseOrder", po.number(), "poLine", 1L, "docDate", "2026-11-30", "period", "2026-11", "currency", "INR"),
                    List.of(m("description", "Developer days", "qtyMilli", qtyMilli, "unitPrice", price)));
            e.act("ps", PsW2.SES, s.number(), "submit", e.user);
            return e.act("ps", PsW2.SES, s.number(), "approve", approver);
        }
    }

    @Test void anApprovedSheetBooksAPostedServiceReceiptOnlyWhileTheSwitchIsOnAndTheOrderAgrees() {
        Fix f = new Fix();
        Doc s = f.approvedSheet(10_000L, 800_000L);   // 10 days at 8,000.00
        long grir0 = f.e.ledgerBalance.applyAsLong("230600");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("ps", PsW2.SES, s.number(), "book", approver(f))).getMessage().contains("switched off"));
        assertEquals("APPROVED", f.e.p.records().of("ps").find(PsW2.SES, s.number()).orElseThrow().status());
        f.e.p.config().values.put(MmW2.CFG_PS_SES_BOOK, true);
        // a price that differs from the order is refused and nothing is booked
        Doc dear = f.approvedSheet(1_000L, 900_000L);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("ps", PsW2.SES, dear.number(), "book", approver(f))).getMessage().contains("priced"));
        assertEquals(grir0, f.e.ledgerBalance.applyAsLong("230600"));
        Doc booked = f.e.act("ps", PsW2.SES, s.number(), "book", approver(f));
        String receipt = Data.str(booked.data(), "receipt");
        assertNotNull(receipt);
        Doc gr = f.e.p.records().of("mm").find(MmDocTypes.GR, receipt).orElseThrow();
        assertEquals("POSTED", gr.status());
        assertEquals(grir0 - 8_000_000L, f.e.ledgerBalance.applyAsLong("230600"), "GR/IR credited with 10 x 8,000.00 as for any service receipt");
        assertEquals(10_000L, Data.lng(Data.lines(f.e.p.records().of("mm").find(MmDocTypes.PO, f.po.number()).orElseThrow().data()).get(0), "receivedMilli"));
    }

    @Test void aGoodsLineAReleasedOrderIsRequiredAndTheCompanyMustAgree() {
        Fix f = new Fix();
        f.e.p.config().values.put(MmW2.CFG_PS_SES_BOOK, true);
        PsServiceEntryBooker b = new PsServiceEntryBooker(() -> f.e.engine, f.e.p.records(), f.e.p.config(), f.e.p.clock());
        var lines = List.of(new com.alphaxine.alphavyne.ps.api.ServiceEntryBooker.Line("x", 1_000L, 800_000L));
        assertThrows(PlatformException.NotFound.class, () -> b.book("1000", "PO-NOPE", 1, "S-1", lines, "u"));
        assertThrows(PlatformException.Invalid.class, () -> b.book("1000", f.po.number(), 9, "S-1", lines, "u"), "no such line");
        assertThrows(PlatformException.Invalid.class, () -> b.book("2000", f.po.number(), 1, "S-1", lines, "u"), "other company code");
        assertThrows(PlatformException.Invalid.class, () -> b.book("1000", f.po.number(), 1, "S-1", List.of(), "u"), "no lines");
    }

    private static Principal approver(Fix f) { return f.approver; }
}
