package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.PostingLookupImpl;
import com.alphaxine.alphavyne.mm.internal.service.CostObjectIssuesImpl;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsPermissions;
import com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-14: the read-only reconciliation of project actuals (Project System) with the ledger: agrees on a clean fixture, shows the missing-booking splits, never posts. */
class Wp14LedgerReconciliationTest {
    final SalesExtFixture f = new SalesExtFixture();
    final LedgerReconciliationService recon = new LedgerReconciliationService(f.e.p.records(), f.e.projects, new PostingLookupImpl(f.e.fiEnv.detStore, f.e.fiEnv.store), new CostObjectIssuesImpl(f.e.p.records()));
    Doc prj;

    Wp14LedgerReconciliationTest() {
        f.e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        prj = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"),
                List.of(ErpEnv.m("wbs", "1", "name", "Civil"), ErpEnv.m("wbs", "1.1", "name", "Foundations", "parent", "1", "budget", 300_000L), ErpEnv.m("wbs", "1.2", "name", "Walls", "parent", "1", "budget", 200_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, prj.number(), "release", f.e.user);
    }

    Doc issue(String wbs, long qty) { return MmCostObjectBookingTest.issue(f.e, "PROJECT", prj.number(), wbs, f.goods, qty); }

    @SuppressWarnings("unchecked") static List<Map<String, Object>> rows(Map<String, Object> m, String k) { return (List<Map<String, Object>>) m.get(k); }

    /** A booking written straight into the store, as a legacy import or a bug might: no Controlling entry, no hook. */
    Doc rawBooking(String source, String element, long amount) {
        Map<String, Object> data = ErpEnv.m("project", prj.number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-19", "amount", amount, "currency", "INR", "costElement", element, "costCentre", "CC-PRJ");
        if (source != null) data.put("source", source);
        Instant at = Instant.parse("2026-11-19T09:30:00Z");
        return f.e.p.records().of("ps").insert(new Doc(0, PsDocTypes.COST, "PC-RAW-" + (source == null ? "N" : source.length()) + amount, "1000", "POSTED", null, java.time.LocalDate.parse("2026-11-19"), "INR", amount, data, "x", at, "x", at, 0));
    }

    @Test void varianceIsZeroWhenBothSidesAgree() {
        String head = f.e.ledgerHead.get();
        Doc mv1 = issue("1.1", 5), mv2 = issue("1.2", 2);
        head = f.e.ledgerHead.get();
        Map<String, Object> r = recon.report(prj.number());
        assertEquals(false, r.get("posts"));
        assertEquals(28_000L, ((Number) r.get("psTotal")).longValue(), "7 pieces at 40.00");
        assertEquals(28_000L, ((Number) r.get("ledgerTotal")).longValue());
        assertEquals(0L, ((Number) r.get("variance")).longValue());
        assertEquals(Boolean.TRUE, r.get("reconciled"));
        assertEquals(2, rows(r, "tied").size());
        assertTrue(rows(r, "unpostedInFi").isEmpty() && rows(r, "unpostedInCo").isEmpty() && rows(r, "controllingDifferences").isEmpty());
        assertEquals(1, rows(r, "byElement").size());
        assertEquals("MATERIAL_CONSUMPTION", rows(r, "byElement").get(0).get("costElement"));
        assertEquals(mv1.data().get("fiNumber"), rows(r, "tied").get(0).get("accountingDocument"));
        assertEquals(head, f.e.ledgerHead.get(), "reading the report writes nothing to the ledger");
        Map<String, Object> p = recon.portfolio(List.of(prj));
        assertEquals(0, ((Number) p.get("projectsToReview")).intValue());
        assertEquals(false, p.get("posts"));
        assertEquals(mv2.number().isEmpty(), false);
    }

    @Test void aGoodsIssueTheProjectNeverBookedShowsAsUnpostedInControlling() {
        Doc mv = issue("1.1", 5);
        // the project cost booking disappears from Project System (reversed in the store without its Controlling counterpart being asked about): the ledger still holds the cost
        Doc booking = f.e.p.records().of("ps").list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number())).get(0);
        assertTrue(f.e.p.records().of("ps").update(booking.withStatus("REVERSED")));
        Map<String, Object> r = recon.report(prj.number());
        assertEquals(0L, ((Number) r.get("psTotal")).longValue());
        assertEquals(20_000L, ((Number) r.get("ledgerTotal")).longValue());
        assertEquals(-20_000L, ((Number) r.get("variance")).longValue());
        assertEquals(1, rows(r, "unpostedInCo").size());
        assertEquals(mv.number(), rows(r, "unpostedInCo").get(0).get("goodsIssue"));
        assertEquals(20_000L, ((Number) rows(r, "unpostedInCo").get(0).get("amount")).longValue());
        assertEquals(Boolean.TRUE, ((Map<String, Object>) r.get("split")).get("explained"));
        assertEquals(Boolean.FALSE, r.get("reconciled"));
        assertEquals(1, ((Number) recon.portfolio(List.of(prj)).get("projectsToReview")).intValue());
    }

    @Test void aProjectCostThatNeverReachedTheLedgerAndOneMissingInControllingAreSplit() {
        issue("1.1", 5);
        f.e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj.number(), "wbs", "1.2", "companyCode", "1000", "postingDate", "2026-11-19", "amount", 7_000L, "currency", "INR", "costElement", "SUBCONTRACT", "description", "booked by hand"), null);
        rawBooking(null, "TRAVEL", 3_000L);       // in Project System only: not in the ledger and not in Controlling
        Map<String, Object> r = recon.report(prj.number());
        assertEquals(30_000L, ((Number) r.get("psTotal")).longValue(), "20 000 issue + 7 000 + 3 000");
        assertEquals(20_000L, ((Number) r.get("ledgerTotal")).longValue());
        assertEquals(10_000L, ((Number) r.get("variance")).longValue());
        assertEquals(2, rows(r, "unpostedInFi").size());
        assertEquals(Boolean.TRUE, ((Map<String, Object>) r.get("split")).get("explained"));
        assertEquals(10_000L, ((Number) ((Map<String, Object>) r.get("split")).get("unpostedInFi")).longValue());
        assertEquals(1, rows(r, "controllingDifferences").size(), "the raw booking has no Controlling entry");
        List<String> elements = rows(r, "byElement").stream().map(x -> (String) x.get("costElement")).toList();
        assertEquals(List.of("MATERIAL_CONSUMPTION", "SUBCONTRACT", "TRAVEL"), elements);
        assertFalse(Boolean.TRUE.equals(r.get("reconciled")));
    }

    @Test void labourAndServiceReceiptsAreListedNotCompared() {
        issue("1.1", 5);
        rawBooking("LABOUR", "LABOUR", 9_000L);
        rawBooking("MM GR-0000042", "MATERIAL_CONSUMPTION", 4_000L);
        Map<String, Object> r = recon.report(prj.number());
        assertEquals(1, rows(r, "controllingOnly").size());
        assertEquals(9_000L, ((Number) r.get("controllingOnlyTotal")).longValue());
        assertEquals(1, rows(r, "notAttributable").size());
        assertEquals(4_000L, ((Number) r.get("notAttributableTotal")).longValue());
        assertEquals(0L, ((Number) r.get("variance")).longValue(), "neither is part of the comparison");
        assertTrue(r.get("banner").toString().contains("Read only"));
    }

    @Test void anUnknownProjectIsNotFoundAndThePermissionExists() {
        assertThrows(PlatformException.NotFound.class, () -> recon.report("PJ-9999999"));
        assertTrue(new PsPermissions().permissions().stream().anyMatch(p -> p.code().equals("ps.reconciliation.read")));
        assertTrue(new com.alphaxine.alphavyne.co.api.CoPermissions().permissions().stream().anyMatch(p -> p.code().equals("co.dashboard.publish")));
    }

    @Test void theReportHasNoWriteEndpoint() {
        for (Method m : com.alphaxine.alphavyne.ps.internal.web.PsController.class.getDeclaredMethods()) {
            String n = m.getName().toLowerCase();
            if (n.contains("ledgerreconciliation")) assertTrue(m.isAnnotationPresent(org.springframework.web.bind.annotation.GetMapping.class), m.getName() + " must be a GET");
        }
        for (Method m : LedgerReconciliationService.class.getDeclaredMethods()) assertFalse(m.getName().matches("(?i).*(post|book|settle|write|insert|save).*"), m.getName());
    }

    @Test void theWbsDrillDownReachesActivitiesAndBookings() {
        issue("1.1", 5);
        Doc net = f.e.create("ps", PsDocTypes.NETWORK, ErpEnv.m("project", prj.number(), "name", "Build", "companyCode", "1000", "startDate", "2026-11-19"),
                List.of(ErpEnv.m("id", "A10", "name", "Pour footing", "wbs", "1.1", "duration", 5L), ErpEnv.m("id", "A20", "name", "Raise walls", "wbs", "1.2", "duration", 8L, "preds", "A10 FS")));
        Map<String, Object> leaf = f.e.projects.wbsActivities(prj.number(), "1.1");
        assertEquals(1, rows(leaf, "activities").size());
        assertEquals("A10", rows(leaf, "activities").get(0).get("id"));
        assertEquals(1, rows(leaf, "bookings").size());
        assertEquals(20_000L, ((Number) leaf.get("bookedTotal")).longValue());
        Map<String, Object> parent = f.e.projects.wbsActivities(prj.number(), "1");
        assertEquals(2, rows(parent, "activities").size(), "a parent element gathers its children");
        assertEquals(List.of("1", "1.1", "1.2"), parent.get("includes"));
        assertThrows(PlatformException.NotFound.class, () -> f.e.projects.wbsActivities(prj.number(), "9"));
        assertEquals(net.number().isEmpty(), false);
    }
}
