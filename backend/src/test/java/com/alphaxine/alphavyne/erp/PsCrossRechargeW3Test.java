package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoIc;
import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsW3;
import com.alphaxine.alphavyne.ps.internal.service.PsCrossRechargeService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PS-062: project labour by employees of another company code is proposed as an intercompany recharge draft. */
class PsCrossRechargeW3Test {
    @SuppressWarnings("unchecked")
    @Test void labourOfAnotherCompanyIsReportedAndDraftedOncePerPeriodAndAnUnknownHomeCompanyIsNeverGuessed() {
        Wave8GradeCostTest.Fix x = new Wave8GradeCostTest.Fix();
        var prj = x.prj();
        Doc approved = x.approve(x.sheet(x.anna, prj));
        Doc other = x.employee("Ben", "G2");
        x.approve(x.sheet(other, "2026-11-23", prj.act("1.1"), prj.act("1.1"), prj.act("1.2")));
        EmployeeDirectory dir = n -> n.equals(x.anna.number()) ? Optional.of(new EmployeeDirectory.Employee(n, "Anna", true, "2000", null)) : Optional.empty();
        try { var f = x.e.p.org().getClass().getDeclaredField("companies"); f.setAccessible(true); ((Map<String, String>) f.get(x.e.p.org())).put("2000", "INR"); } catch (Exception ex) { throw new IllegalStateException(ex); }
        PsCrossRechargeService svc = new PsCrossRechargeService(x.e.labourCost, dir, x.e.p.records(), x.e.p.config(), x.e.engine);
        Map<String, Object> r = svc.report(x.project.number(), null, null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(1, rows.size());
        assertEquals("2000", rows.get(0).get("providerCompany"));
        assertEquals("NO_AGREEMENT", rows.get(0).get("status"));
        assertTrue(Data.lng(rows.get(0), "cost") > 0);
        assertEquals(1, ((List<?>) r.get("unknownHomeCompany")).size(), "Ben's home company is unknown: listed, not recharged");
        assertThrows(PlatformException.Conflict.class, () -> svc.draft(x.project.number(), java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30"), null, x.e.user), "switch off");
        x.e.p.config().values.put(PsW3.CFG_CROSS_RECHARGE, true);
        Map<String, Object> none = svc.draft(x.project.number(), java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30"), null, x.e.user);
        assertEquals(0, ((List<?>) none.get("created")).size());
        assertEquals(1, ((List<?>) none.get("skipped")).size(), "no agreement");
        x.e.refs.create("co", CoIc.AGREEMENT, new ReferenceService.Change("IC2", true, ErpEnv.m("name", "Staff", "providerCompany", "2000", "providerCostCentre", "CC-PRJ", "receiverCompany", "1000", "receiverCostCentre", "CC-PRJ", "validFrom", "2026-04-01")), x.e.user);
        Map<String, Object> made = svc.draft(x.project.number(), java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30"), null, x.e.user);
        assertEquals(1, ((List<?>) made.get("created")).size());
        Map<String, Object> again = svc.draft(x.project.number(), java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30"), null, x.e.user);
        assertEquals(0, ((List<?>) again.get("created")).size(), "once per project, period and provider");
        assertThrows(PlatformException.Invalid.class, () -> svc.draft(x.project.number(), null, null, null, x.e.user), "a period is required");
    }
}
