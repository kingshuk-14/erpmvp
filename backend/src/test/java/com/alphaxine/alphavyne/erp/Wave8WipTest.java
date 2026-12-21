package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WP-07 (CR-02): unbilled revenue and WIP, read only. Rates (WP-04 fixture): G2 bill 1,200.00/h until 2026-11-17 and 1,400.00/h from 2026-11-18, cost 500.00 / 600.00 (minor units below).
 * Project A (partially billed): week of 2026-11-16 = 8 h (11-16) + 7.5 h (11-17) at the old rate + 8 h (11-18) at the new rate = 960,000 + 900,000 + 1,120,000 = 2,980,000 at bill rate;
 * a subcontract of 300,000 on 11-10 and one of 100,000 on 10-20 (passed on at cost). Work done = 3,380,000. Project B (fully billed): week of 2026-11-09, 23.5 h at the old rate = 2,820,000.
 */
class Wave8WipTest {
    static final class W {
        final Wave8GradeCostTest.Fix x = new Wave8GradeCostTest.Fix();
        final Doc a = x.project, b;

        W() {
            x.approve(x.sheet(x.anna, x.prj()));
            x.subcontract(300_000L);
            x.e.create("ps", PsDocTypes.COST, ErpEnv.m("project", a.number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-10-20", "amount", 100_000L, "currency", "INR", "costElement", "Subcontract (demo)"), null);
            b = x.project(5_000_000L, 5_000_000L);
            Doc ben = x.employee("Ben", "G2");
            x.approve(x.sheet(ben, "2026-11-09", b.number() + "/1.1", b.number() + "/1.1", b.number() + "/1.2"));
        }

        Doc plan(Doc p, long contract, long advBp, long retBp, long stageBp) {
            Doc pl = x.e.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", contract, "advanceBp", advBp, "retentionBp", retBp), stageBp >= 10000 ? List.of(ErpEnv.m("name", "Stage", "percentBp", stageBp)) : List.of(ErpEnv.m("name", "Stage", "percentBp", stageBp), ErpEnv.m("name", "Rest", "percentBp", 10000 - stageBp)));
            x.e.engine.transition("ps", "BILLPLAN", pl.number(), "activate", Map.of(), x.e.user);
            return pl;
        }

        void stage(Doc pl) {
            x.e.engine.transition("ps", "BILLPLAN", pl.number(), "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off (demo)"), x.e.user);
            x.e.engine.transition("ps", "BILLPLAN", pl.number(), "invoice_stage", Map.of("line", 1L), x.e.user);
        }

        Map<String, Object> report(String from, String to) { return x.e.wip.report("1000", LocalDate.parse(from), LocalDate.parse(to), null, x.e.user); }

        @SuppressWarnings("unchecked")
        static Map<String, Object> row(Map<String, Object> rep, Doc p) { return ((List<Map<String, Object>>) rep.get("projects")).stream().filter(r -> p.number().equals(r.get("project"))).findFirst().orElseThrow(); }

        @SuppressWarnings("unchecked")
        static Map<String, Object> rec(Map<String, Object> projectRow) { return (Map<String, Object>) projectRow.get("reconciliation"); }
    }

    @Test void partiallyBilledProjectAndFullyBilledProjectMatchTheHandComputedFigures() {
        W w = new W();
        w.stage(w.plan(w.a, 2_000_000L, 0, 0, 5000));      // gross 1,000,000
        w.stage(w.plan(w.b, 2_820_000L, 0, 0, 10000));     // gross 2,820,000
        Map<String, Object> rep = w.report("2026-11-01", "2026-11-30");
        Map<String, Object> ra = W.rec(W.row(rep, w.a)), rb = W.rec(W.row(rep, w.b));
        assertEquals(3_380_000L, Data.lng(ra, "workValueToDate"), "2,980,000 hours at bill rate + 400,000 costs at cost");
        assertEquals(1_000_000L, Data.lng(ra, "billedInPeriod"));
        assertEquals(2_380_000L, Data.lng(ra, "unbilledAtPeriodEnd"));
        assertEquals(3_380_000L, Data.lng(ra, "revenueRecognisedToDate"));
        assertEquals(0L, Data.lng(ra, "variance"));
        assertEquals(0L, Data.lng(rb, "unbilledAtPeriodEnd"), "fully billed");
        assertEquals(2_820_000L, Data.lng(rb, "workValueToDate"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) W.row(rep, w.a).get("rows");
        assertEquals(2, rows.size());
        assertEquals(0L, Data.lng(rows.get(0), "unbilled"), "billing is applied to the oldest work first: October is covered");
        assertEquals(2_380_000L, Data.lng(rows.get(1), "unbilled"));
        assertEquals(1_255_000L, Data.lng(rows.get(1), "labourCost"), "the same hours at grade cost rates");
        @SuppressWarnings("unchecked") Map<String, Object> t = ((List<Map<String, Object>>) rep.get("totals")).get(0);
        assertEquals(2_380_000L, Data.lng(t, "unbilledAtPeriodEnd"));
        assertEquals(false, rep.get("posts"));
        assertTrue(String.valueOf(rep.get("banner")).startsWith("NOT POSTED"));
    }

    @Test void billingBeforeThePeriodAndTheCutOffDate() {
        W w = new W();
        w.stage(w.plan(w.a, 2_000_000L, 0, 0, 5000));      // invoiced 2026-11-19
        Map<String, Object> later = W.rec(W.row(w.report("2026-11-20", "2026-11-30"), w.a));
        assertEquals(1_000_000L, Data.lng(later, "billedBeforePeriod"));
        assertEquals(0L, Data.lng(later, "billedInPeriod"));
        assertEquals(2_380_000L, Data.lng(later, "unbilledAtPeriodEnd"));
        Map<String, Object> early = W.rec(W.row(w.report("2026-11-01", "2026-11-17"), w.a));
        assertEquals(1_860_000L + 300_000L + 100_000L, Data.lng(early, "workValueToDate"), "only the hours to 11-17 at the old bill rate, and costs to then");
        assertEquals(0L, Data.lng(early, "billedToDate"), "the invoice of 11-19 is after the period end");
        assertEquals(2_260_000L, Data.lng(early, "unbilledAtPeriodEnd"));
    }

    @Test void advanceIsNotRevenueAndStageIsCountedAtGross() {
        W w = new W();
        Doc pl = w.plan(w.a, 1_000_000L, 2000, 1000, 10000);
        w.x.e.engine.transition("ps", "BILLPLAN", pl.number(), "invoice_advance", Map.of(), w.x.e.user);   // 200,000 liability
        w.stage(pl);                                                                                            // gross 1,000,000, recovery 200,000, retention 100,000, net 700,000
        Map<String, Object> r = W.rec(W.row(w.report("2026-11-01", "2026-11-30"), w.a));
        assertEquals(1_000_000L, Data.lng(r, "billedToDate"), "gross of the stage; the advance is recovered inside it and not counted twice");
        assertEquals(2_380_000L, Data.lng(r, "unbilledAtPeriodEnd"));
        assertEquals(0L, Data.lng(r, "billingControlVariance"), "Sales and the plan agree");
    }

    @Test void billingAheadOfWorkIsShownAsExcessAndNeverNetted() {
        W w = new W();
        w.stage(w.plan(w.a, 4_000_000L, 0, 0, 10000));
        Map<String, Object> rep = w.report("2026-11-01", "2026-11-30");
        Map<String, Object> r = W.rec(W.row(rep, w.a));
        assertEquals(0L, Data.lng(r, "unbilledAtPeriodEnd"));
        assertEquals(620_000L, Data.lng(r, "billedInExcess"));
        assertEquals(-620_000L, Data.lng(r, "variance"), "work done 3,380,000 minus (4,000,000 billed + 0 unbilled)");
        assertTrue(rep.get("warnings").toString().contains("Billed in excess"));
    }

    @Test void aBillingDocumentUnknownToThePlanShowsUpAsAControlVariance() {
        W w = new W();
        w.x.invoice(50_000L);
        Map<String, Object> rep = w.report("2026-11-01", "2026-11-30");
        Map<String, Object> r = W.rec(W.row(rep, w.a));
        assertEquals(50_000L, Data.lng(r, "billingControlVariance"));
        assertEquals(50_000L, Data.lng(r, "billedToDate"), "counted at its net, since there is no gross");
        assertTrue(rep.get("warnings").toString().contains("differ"));
    }

    @Test void hoursWithoutBillRateOrRateAreListedNotValuedAtZero() {
        W w = new W();
        w.x.rate("G3-A", "G3", 30_000L, null, "INR", "2026-04-01", null);
        Doc carl = w.x.employee("Carl", "G3"), dina = w.x.employee("Dina", "G9");
        w.x.approve(w.x.sheet(carl, "2026-11-02", w.a.number() + "/1.1", w.a.number() + "/1.1", w.a.number() + "/1.2"));
        w.x.approve(w.x.sheet(dina, "2026-11-02", w.a.number() + "/1.1", w.a.number() + "/1.1", w.a.number() + "/1.2"));
        Map<String, Object> rep = w.report("2026-11-01", "2026-11-30");
        Map<String, Object> p = W.row(rep, w.a);
        assertEquals(23_500L, Data.lng(p, "unpricedHoursMilli"));
        assertEquals(23_500L, Data.lng(p, "unratedHoursMilli"));
        assertEquals(3_380_000L, Data.lng(W.rec(p), "workValueToDate"), "neither adds to revenue");
        assertEquals(1_255_000L + 705_000L, Data.lng(((List<Map<String, Object>>) p.get("rows")).get(1), "labourCost"), "the unpriced hours still show their cost (23.5 h x 300.00)");
        assertTrue(rep.get("warnings").toString().contains("without a bill rate"));
    }

    @Test void journalTemplateTiesToTheReportHasAccountKeyParametersAndABlankSignOff() {
        W w = new W();
        w.stage(w.plan(w.a, 2_000_000L, 0, 0, 5000));
        w.stage(w.plan(w.b, 2_820_000L, 0, 0, 10000));
        Map<String, Object> rep = w.report("2026-11-01", "2026-11-30");
        long unbilled = Data.lng(((List<Map<String, Object>>) rep.get("totals")).get(0), "unbilledAtPeriodEnd");
        Map<String, Object> j = w.x.e.wip.journal("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, null, "UNB-1400", null, w.x.e.user);
        String csv = String.valueOf(j.get("content"));
        assertEquals(unbilled, Data.lng(j, "total"));
        long dr = 0, cr = 0;
        for (String line : csv.split("\n")) {
            String[] c = line.split(",", -1);
            if (c[0].startsWith("R")) continue;   // reversal lines of the prior month (A-763) are checked in their own test
            if (c.length > 6 && c[2].equals("Dr")) { dr += Long.parseLong(c[4]); assertEquals("UNB-1400", c[1], "the account key is a parameter"); }
            if (c.length > 6 && c[2].equals("Cr")) { cr += Long.parseLong(c[5]); assertEquals("PROJECT_REVENUE", c[1], "the default key from configuration"); }
        }
        assertEquals(unbilled, dr); assertEquals(unbilled, cr);
        assertTrue(csv.contains("Total,,,," + unbilled + "," + unbilled));
        assertTrue(csv.contains("NOT POSTED"));
        assertTrue(csv.contains("Reviewed by (CA),\n") && csv.contains("Signature,\n"), "blank sign-off block");
        assertFalse(csv.contains(w.b.number() + ","), "a project with nothing unbilled has no line");
        assertEquals("text/csv", j.get("mediaType"));
    }

    @Test void eachMonthsJournalReversesThePriorMonthsAndTheFooterStatesTheApproximation() {   // A-763 (CA, 2026-12-08)
        W w = new W();
        w.stage(w.plan(w.a, 2_000_000L, 0, 0, 5000));
        long novUnbilled = Data.lng(((List<Map<String, Object>>) w.report("2026-11-01", "2026-11-30").get("totals")).get(0), "unbilledAtPeriodEnd");
        assertTrue(novUnbilled > 0);
        Map<String, Object> dec = w.x.e.wip.journal("1000", LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), null, null, "UNB-1400", null, w.x.e.user);
        String csv = String.valueOf(dec.get("content"));
        assertEquals(novUnbilled, Data.lng(dec, "reversalTotal"), "the prior month-end figure is reversed");
        assertEquals("2026-11-30", dec.get("reversalOf"));
        long revDr = 0, revCr = 0, newDr = 0, newCr = 0;
        for (String line : csv.split("\n")) {
            String[] c = line.split(",", -1);
            if (c.length < 8) continue;
            boolean rev = c[0].startsWith("R") && "Y".equals(c[7]);
            if (c[2].equals("Dr")) { if (rev) { revDr += Long.parseLong(c[4]); assertEquals("PROJECT_REVENUE", c[1], "the reversal debits revenue"); } else { newDr += Long.parseLong(c[4]); assertEquals("UNB-1400", c[1]); } }
            if (c[2].equals("Cr")) { if (rev) { revCr += Long.parseLong(c[5]); assertEquals("UNB-1400", c[1], "the reversal credits the unbilled revenue account"); } else newCr += Long.parseLong(c[5]); }
        }
        assertEquals(novUnbilled, revDr); assertEquals(novUnbilled, revCr);
        assertEquals(Data.lng(dec, "total"), newDr); assertEquals(newDr, newCr);
        assertTrue(csv.contains("applied by value to the oldest work first"), "the footer says it is an approximation");
        assertTrue(csv.contains("approximation"));
        assertTrue(String.valueOf(w.report("2026-11-01", "2026-11-30").get("note")).contains("approximation"), "the report says so too");
        assertEquals(0L, Data.lng(w.x.e.wip.journal("1000", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"), null, null, null, null, w.x.e.user), "reversalTotal"), "nothing to reverse in the first month");
    }

    @Test void nothingIsPostedOrCreated() {
        W w = new W();
        w.stage(w.plan(w.a, 2_000_000L, 0, 0, 5000));
        String head = w.x.e.ledgerHead.get();
        int costs = w.x.e.p.records().of("ps").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsDocTypes.COST).limit(10_000)).size();
        w.report("2026-11-01", "2026-11-30");
        w.x.e.wip.journal("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, null, null, null, w.x.e.user);
        assertEquals(head, w.x.e.ledgerHead.get(), "the ledger hash chain is unchanged");
        assertEquals(costs, w.x.e.p.records().of("ps").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsDocTypes.COST).limit(10_000)).size(), "no booking was created");
    }

    @Test void companyAccessAndPeriodAreChecked() {
        W w = new W();
        Principal other = new Principal("u-x", "nobody", "nobody", w.x.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("2000")));
        assertThrows(PlatformException.Forbidden.class, () -> w.x.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, other));
        assertThrows(PlatformException.Invalid.class, () -> w.x.e.wip.report("1000", LocalDate.parse("2026-12-01"), LocalDate.parse("2026-11-30"), null, w.x.e.user));
        assertThrows(PlatformException.Invalid.class, () -> w.x.e.wip.report("1000", null, LocalDate.parse("2026-11-30"), null, w.x.e.user));
        assertThrows(PlatformException.NotFound.class, () -> w.x.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "PJ-NOPE", w.x.e.user));
    }
}
