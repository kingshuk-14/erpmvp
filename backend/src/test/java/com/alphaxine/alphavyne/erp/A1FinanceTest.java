package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.AgingService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 Finance on the real services over in-memory stores: payment terms (FI-055), customer data and dunning (FI-074, FI-082), asset movement schedule (FI-114). */
class A1FinanceTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static void term(A1Env e, String code, long days, Object... more) {
        Map<String, Object> f = m("name", "Net " + days, "netDays", days);
        for (int i = 0; i + 1 < more.length; i += 2) f.put(String.valueOf(more[i]), more[i + 1]);
        e.refs.create("fi", FiA1.PAYMENT_TERM, new Change(code, true, f), e.user);
    }

    // ---- FI-055 ---------------------------------------------------------------------------------------------------------------------

    @Test void paymentTermsAreValidatedLikeMasterData() {
        A1Env e = A1Env.inMemory();
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 5000L)).getMessage().contains("between 0 and 3650"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 30L, "instalments", "30:5000,60:4000")).getMessage().contains("add up to 10000"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 30L, "instalments", "60:5000,30:5000")).getMessage().contains("must increase"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 30L, "discount1Days", 10L)).getMessage().contains("needs both days and basis points"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 30L, "discount1Days", 40L, "discount1Bp", 200L)).getMessage().contains("cannot exceed the net days"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> term(e, "BAD", 30L, "baseline", "NEVER")).getMessage().contains("must be one of"));
        term(e, "N45", 45L, "baseline", "MONTH_END", "discount1Days", 10L, "discount1Bp", 200L);
        assertEquals("ACTIVE", e.refs.list("fi", FiA1.PAYMENT_TERM, e.user).get(0).status());
        // the vendor data must name a vendor and an active term
        String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.VENDOR_FI, new Change(customer, true, m("paymentTerm", "N45")), e.user)).getMessage().contains("not a vendor"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.VENDOR_FI, new Change(vendor, true, m("paymentTerm", "NOPE")), e.user)).getMessage().contains("not an active PAYMENT_TERM"));
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(vendor, true, m("paymentTerm", "N45")), e.user);
    }

    @Test void theVendorTermDecidesTheDueDateOnlyWhenTheMasterIsSwitchedOn() {
        A1Env e = A1Env.inMemory();
        String slow = e.partner("VENDOR"), plain = e.partner("VENDOR");
        term(e, "N60", 60L);
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(slow, true, m("paymentTerm", "N60")), e.user);
        e.vendorInvoice(slow, "2026-11-19", 5_000L);
        e.vendorInvoice(plain, "2026-11-19", 7_000L);
        // master off (default): both vendors are due after the company-wide 30 days
        Doc off = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null).number(), "propose", e.user);
        assertEquals(12_000L, off.amount());
        // master on: the 60-day vendor is not due yet, the vendor without a term keeps the company-wide days
        e.p.config().values.put(FiA1.CFG_TERMS_MASTER, true);
        Doc on = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null).number(), "propose", e.user);
        assertEquals(7_000L, on.amount());
        Doc later = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2027-01-18", "postingDate", "2027-01-18"), null).number(), "propose", e.user);
        assertEquals(12_000L, later.amount(), "60 days after 2026-11-19 is 2027-01-18");
        // the due schedule says which rule decided, and the ageing follows it
        var sched = e.termsService.schedule("1000", "AP", slow, e.p.subledger().openItems("1000", "AP", slow, true), 30L, java.time.LocalDate.parse("2026-12-20"));
        assertEquals("N60", sched.get(0).get("term")); assertEquals("2027-01-18", sched.get(0).get("dueDate")); assertEquals(0L, ((Number) sched.get(0).get("daysOverdue")).longValue());
        AgingService aging = new AgingService(e.p.subledger(), e.p.config(), e.termsService);
        Map<String, Object> ag = aging.aging("1000", "AP", java.time.LocalDate.parse("2026-12-20"), null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) ag.get("rows");
        Map<String, Object> slowRow = rows.stream().filter(r -> slow.equals(r.get("partner"))).findFirst().orElseThrow();
        assertEquals(5_000L, ((Number) ((List<?>) slowRow.get("buckets")).get(0)).longValue(), "not due yet for the 60-day vendor");
    }

    @Test void monthEndBaselineAndInstalmentTerms() {
        A1Env e = A1Env.inMemory();
        e.p.config().values.put(FiA1.CFG_TERMS_MASTER, true);
        String v1 = e.partner("VENDOR"), v2 = e.partner("VENDOR");
        term(e, "ME30", 30L, "baseline", "MONTH_END");
        term(e, "INST", 30L, "instalments", "30:5000,60:5000");
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(v1, true, m("paymentTerm", "ME30")), e.user);
        e.refs.create("fi", FiA1.VENDOR_FI, new Change(v2, true, m("paymentTerm", "INST")), e.user);
        e.vendorInvoice(v1, "2026-11-10", 5_000L);
        e.vendorInvoice(v2, "2026-11-10", 9_000L);
        var s = e.termsService.schedule("1000", "AP", v1, e.p.subledger().openItems("1000", "AP", v1, true), 30L, java.time.LocalDate.parse("2026-12-01"));
        assertEquals("2026-12-30", s.get(0).get("dueDate"), "end of November plus 30 days");
        // an instalment vendor is skipped with the reason (fail closed): never paid early or in part by the run
        Doc r = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2027-02-28", "postingDate", "2027-02-28"), null).number(), "propose", e.user);
        assertEquals(5_000L, r.amount());
        assertTrue(String.valueOf(r.data().get("skipped")).contains("instalments"));
        assertEquals(List.of("2026-12-10", "2027-01-09"), e.termsService.schedule("1000", "AP", v2, e.p.subledger().openItems("1000", "AP", v2, true), 30L, java.time.LocalDate.parse("2026-12-01")).get(0).get("instalmentDates"));
    }

    @Test void withEveryFlagOffTheLedgerIsIdenticalWhateverMasterDataExists() {
        String[] heads = new String[2];
        for (int k = 0; k < 2; k++) {
            A1Env e = A1Env.inMemory();
            String v = e.partner("VENDOR");
            if (k == 1) { term(e, "N90", 90L, "baseline", "MONTH_END", "instalments", "30:5000,90:5000"); e.refs.create("fi", FiA1.VENDOR_FI, new Change(v, true, m("paymentTerm", "N90")), e.user); }
            e.vendorInvoice(v, "2026-10-01", 20_000L);
            Doc run = e.act("fi", FiDocTypes.PAYRUN, e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-20", "postingDate", "2026-12-20"), null).number(), "propose", e.user);
            e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", e.user);
            heads[k] = String.join(";", e.ledgerChain.get());
        }
        assertEquals(heads[0], heads[1], "terms master data without the switch changes nothing in the ledger");
    }

    // ---- FI-074 / FI-082 --------------------------------------------------------------------------------------------------------------

    @Test void customerFinanceDataAndShipToAreValidated() {
        A1Env e = A1Env.inMemory();
        String c = e.partner("CUSTOMER"), v = e.partner("VENDOR");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.CUSTOMER_FI, new Change(v, true, m()), e.user)).getMessage().contains("not a customer"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.CUSTOMER_FI, new Change(c, true, m("reconAccount", "220100")), e.user)).getMessage().contains("not an AR reconciliation account"));
        e.p.config().values.put(FiA1.CFG_GSTIN_PATTERN, "[0-9A-Z]{15}");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.CUSTOMER_FI, new Change(c, true, m("gstins", "SHORT")), e.user)).getMessage().contains("does not match the pattern"));
        e.refs.create("fi", FiA1.CUSTOMER_FI, new Change(c, true, m("reconAccount", "150100", "gstins", "ABCDE1234F1Z5XY, 11AAAAA0000A1Z5")), e.user);
        e.refs.create("fi", FiA1.CUSTOMER_SHIPTO, new Change("SHIP1", true, m("name", "Pune site", "customer", c, "gstin", "ABCDE1234F1Z5XY", "address", "Pune")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.CUSTOMER_SHIPTO, new Change("SHIP2", true, m("name", "x", "customer", v)), e.user)).getMessage().contains("not a customer"));
    }

    private void procedure(A1Env e, String code, long... days) {
        e.refs.create("fi", FiDocTypes.DUNNING_PROCEDURE, new Change(code, true, m("name", code)), e.user);
        for (int i = 0; i < days.length; i++) e.refs.create("fi", FiDocTypes.DUNNING_LEVEL, new Change(code + (i + 1), true, m("name", "L" + (i + 1), "procedure", code, "level", (long) (i + 1), "daysOverdue", days[i], "fee", 50L * (i + 1),
                "interestBp", 1_200L, "minDaysSincePrevious", 14L, "noticeText", "Please pay the open invoices.")), e.user);
    }

    private Doc dunning(A1Env e, String proc, String runDate) {
        Doc d = e.create("fi", FiDocTypes.DUNNINGRUN, m("companyCode", "1000", "procedure", proc, "runDate", runDate), null);
        return e.act("fi", FiDocTypes.DUNNINGRUN, d.number(), "propose", e.user);
    }

    @Test void dunningUsesTheCustomersProcedureCarriesTheLevelAndRecordsInterestWithoutPosting() {
        A1Env e = A1Env.inMemory();
        procedure(e, "STD", 7, 21, 45);
        procedure(e, "GENTLE", 60);
        String c = e.partner("CUSTOMER"), g = e.partner("CUSTOMER");
        e.refs.create("fi", FiA1.CUSTOMER_FI, new Change(g, true, m("dunningProcedure", "GENTLE")), e.user);
        e.customerInvoice(c, "2026-09-01", 100_000L);
        e.customerInvoice(g, "2026-09-01", 100_000L);
        // flags off: both customers follow the run's procedure, level 3 for 61 days overdue
        Doc plain = dunning(e, "STD", "2026-12-01");
        assertEquals(2, ((List<?>) plain.data().get("notices")).size());
        assertEquals(3L, Data.lng((Map<String, Object>) ((List<?>) plain.data().get("notices")).get(0), "level"));
        assertFalse(((Map<?, ?>) ((List<?>) plain.data().get("notices")).get(0)).containsKey("interest"), "no interest unless switched on");
        // customer procedure on: the gentle customer's first level is at 60 days, so level 1 with its fee
        e.p.config().values.put(FiA1.CFG_DUNNING_CUSTOMER_PROC, true);
        e.p.config().values.put(FiA1.CFG_DUNNING_INTEREST, true);
        e.p.config().values.put(FiA1.CFG_DUNNING_DAY_BASIS, 365L);
        Doc own = dunning(e, "STD", "2026-12-01");
        Map<String, Object> gentle = ((List<?>) own.data().get("notices")).stream().map(x -> (Map<String, Object>) x).filter(n -> g.equals(n.get("customer"))).findFirst().orElseThrow();
        assertEquals(1L, Data.lng(gentle, "level")); assertEquals("GENTLE", gentle.get("procedure"));
        // 100,000 x 12% x 61 / 365 = 2,005.48 -> 2,005 (rounded half up), recorded only
        assertEquals(2_005L, Data.lng(gentle, "interest"));
        long headBefore = e.ledgerChain.get().size();
        // carry on: issue the run, then the next run does not notify the same level again
        e.p.config().values.put(FiA1.CFG_DUNNING_CARRY, true);
        Doc issued = e.act("fi", FiDocTypes.DUNNINGRUN, own.number(), "issue", e.user);
        assertEquals("ISSUED", issued.status());
        Doc again = dunning(e, "STD", "2026-12-08");
        assertEquals(0, ((List<?>) again.data().get("notices")).size());
        assertEquals(2, ((List<?>) again.data().get("held")).size());
        assertTrue(String.valueOf(again.data().get("held")).contains("already notified at level"));
        assertEquals(headBefore, e.ledgerChain.get().size(), "dunning never posts: the ledger did not move");
        // the printable notice carries the wording the customer supplied, the open invoice and the recorded interest
        Map<String, Object> notice = e.fiEnv == null ? Map.of() : new com.alphaxine.alphavyne.fi.internal.service.CashApplicationService(e.p.subledger(), e.p.posting(), e.p.records(), e.p.config(), e.p.org(), null, null, e.termsService).notice(issued, g);
        assertTrue(String.valueOf(notice.get("text")).contains("Please pay the open invoices.") && String.valueOf(notice.get("text")).contains("Interest recorded: 2005"));
    }

    // ---- FI-114 -----------------------------------------------------------------------------------------------------------------------

    private void runDep(A1Env e, String period) {
        Doc r = e.create("fi", FiDocTypes.DEPRUN, m("companyCode", "1000", "period", period, "postingDate", YearMonth.parse(period).atEndOfMonth().toString()), null);
        e.act("fi", FiDocTypes.DEPRUN, r.number(), "post", e.user);
    }

    private Doc asset(A1Env e, String cls, String date, long cost) {
        Doc a = e.create("fi", FiDocTypes.ASSET, m("companyCode", "1000", "assetClass", cls, "description", "Laptop batch", "acquisitionDate", date, "currency", "INR", "acquisitionCost", cost, "residualValue", 0L), null);
        return e.act("fi", FiDocTypes.ASSET, a.number(), "capitalise", e.user);
    }

    @Test void theAssetMovementScheduleExplainsTheClosingBlockAndTiesToTheRegister() {
        A1Env e = A1Env.inMemory();
        e.p.config().values.put("fi.asset.allow_unsigned_rates", true);
        e.refs.create("fi", FiDocTypes.ASSET_CLASS, new Change("IT", true, m("name", "IT equipment", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 36L)), e.user);
        e.refs.create("fi", FiDocTypes.ASSET_CLASS, new Change("FURN", true, m("name", "Furniture", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 12L)), e.user);
        Doc a = asset(e, "IT", "2026-04-10", 3_600_000L);
        for (String p : new String[] {"2026-04", "2026-05", "2026-06"}) runDep(e, p);
        Doc b = asset(e, "FURN", "2026-07-05", 1_200_000L);
        runDep(e, "2026-07"); runDep(e, "2026-08");
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "revalue", m("newGrossValue", 3_900_000L, "revaluationDate", "2026-08-20"), e.user);
        e.engine.transition("fi", FiDocTypes.ASSET, b.number(), "dispose", m("disposalDate", "2026-09-15", "proceeds", 900_000L), e.user);
        Map<String, Object> q2 = e.assetSchedule.schedule("1000", java.time.LocalDate.parse("2026-07-01"), java.time.LocalDate.parse("2026-09-30"));
        @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) q2.get("total");
        assertEquals(3_600_000L, Data.lng(t, "openingGross")); assertEquals(1_200_000L, Data.lng(t, "additions")); assertEquals(300_000L, Data.lng(t, "revaluation"));
        assertEquals(1_200_000L, Data.lng(t, "disposals")); assertEquals(3_900_000L, Data.lng(t, "closingGross"));
        assertEquals(300_000L, Data.lng(t, "openingAccumulated")); assertEquals(400_000L, Data.lng(t, "depreciationCharge")); assertEquals(200_000L, Data.lng(t, "accumulatedOnDisposals")); assertEquals(500_000L, Data.lng(t, "closingAccumulated"));
        assertEquals(3_400_000L, Data.lng(t, "closingNetBlock"));
        assertTrue((Boolean) q2.get("balanced"));
        // the whole financial year, and the register agree on the closing figures
        Map<String, Object> fy = e.assetSchedule.schedule("1000", java.time.LocalDate.parse("2026-04-01"), java.time.LocalDate.parse("2027-03-31"));
        @SuppressWarnings("unchecked") Map<String, Object> ft = (Map<String, Object>) fy.get("total");
        var reg = e.assets.register("1000", null);
        assertEquals(reg.totalCost(), Data.lng(ft, "closingGross")); assertEquals(reg.totalAccumulated(), Data.lng(ft, "closingAccumulated")); assertEquals(reg.totalNetBookValue(), Data.lng(ft, "closingNetBlock"));
        assertEquals(0L, Data.lng(ft, "openingGross")); assertEquals(4_800_000L, Data.lng(ft, "additions"));
        assertTrue((Boolean) fy.get("balanced"));
        // forecast: the remaining asset depreciates by the same amount each month; nothing was written
        long runsBefore = e.p.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiDocTypes.DEPRUN)).size();
        Map<String, Object> fc = e.assetSchedule.forecast("1000", YearMonth.parse("2026-09"), 6);
        assertEquals(6, ((List<?>) fc.get("rows")).size());
        long first = Data.lng((Map<String, Object>) ((List<?>) fc.get("rows")).get(0), "book1");
        assertTrue(first > 0);
        assertTrue(Math.abs(6 * first - Data.lng(fc, "totalBook1")) <= 6);   // rounding of the remaining balance can move a month by one paisa
        assertEquals(0L, Data.lng(fc, "catchUpBook1"));
        assertEquals(runsBefore, e.p.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiDocTypes.DEPRUN)).size());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.assetSchedule.forecast("1000", YearMonth.parse("2026-09"), 500)).getMessage().contains("1 to 120"));
    }

    // ---- FI-146 -----------------------------------------------------------------------------------------------------------------------

    @Test void withChangeControlOnAMasterDataChangeNeedsASecondPersonAndLeavesAnAuditedTrail() {
        A1Env e = A1Env.inMemory();
        term(e, "N30", 30L);
        e.p.config().values.put(FiA1.CFG_CHANGE_CONTROL, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.refs.update("fi", FiA1.PAYMENT_TERM, "N30", new Change("N30", null, m("name", "Net 30", "netDays", 31L)), e.user)).getMessage().contains("Change control is on"));
        Doc mc = e.create("fi", FiA1.MASTER_CHANGE, m("kind", FiA1.PAYMENT_TERM, "code", "n30", "fieldsText", "netDays=45", "reason", "contract renegotiated"), null);
        assertEquals("DRAFT", mc.status());
        assertEquals(30L, Data.lng(e.refs.find("fi", FiA1.PAYMENT_TERM, "N30").orElseThrow().data(), "netDays"), "a request changes nothing by itself");
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> e.act("fi", FiA1.MASTER_CHANGE, mc.number(), "apply", e.user)).getMessage().contains("second person"));
        e.act("fi", FiA1.MASTER_CHANGE, mc.number(), "apply", e.approver);
        assertEquals(45L, Data.lng(e.refs.find("fi", FiA1.PAYMENT_TERM, "N30").orElseThrow().data(), "netDays"));
        assertEquals("Net 30", Data.str(e.refs.find("fi", FiA1.PAYMENT_TERM, "N30").orElseThrow().data(), "name"), "fields not named in the request stay");
        assertTrue(((com.alphaxine.alphavyne.platform.testsupport.RecordingAudit) e.p.audit()).events.stream().anyMatch(a -> String.valueOf(a).contains("CHANGE_REQUEST:" + mc.number())), "the audit trail names the change request");
        // a new record through a request, a bad value is refused while it is still a draft, and a rejected request is closed
        Doc add = e.create("fi", FiA1.MASTER_CHANGE, m("kind", FiA1.PAYMENT_TERM, "code", "N60", "fieldsText", "name=Net 60\nnetDays=60", "reason", "new term"), null);
        e.act("fi", FiA1.MASTER_CHANGE, add.number(), "apply", e.approver);
        assertEquals(60L, Data.lng(e.refs.find("fi", FiA1.PAYMENT_TERM, "N60").orElseThrow().data(), "netDays"));
        assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiA1.MASTER_CHANGE, m("kind", FiA1.PAYMENT_TERM, "code", "N30", "fieldsText", "netDays=ten", "reason", "x"), null));
        assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiA1.MASTER_CHANGE, m("kind", FiA1.PAYMENT_TERM, "code", "N30", "fieldsText", "colour=red", "reason", "x"), null));
        Doc rej = e.create("fi", FiA1.MASTER_CHANGE, m("kind", FiA1.PAYMENT_TERM, "code", "N30", "fieldsText", "netDays=50", "reason", "x"), null);
        e.act("fi", FiA1.MASTER_CHANGE, rej.number(), "reject", e.approver);
        assertThrows(PlatformException.class, () -> e.act("fi", FiA1.MASTER_CHANGE, rej.number(), "apply", e.approver));
        assertEquals(45L, Data.lng(e.refs.find("fi", FiA1.PAYMENT_TERM, "N30").orElseThrow().data(), "netDays"));
    }

    // ---- FI-012 -----------------------------------------------------------------------------------------------------------------------

    @Test void anAccountCanBeRenamedRemappedBlockedAndFlaggedForDeletionButNeverDeletedOrPostedTo() {
        A1Env e = A1Env.inMemory();
        var ledger = e.fiEnv.ledger;
        var store = e.fiEnv.store;
        e.journal("2026-05-02", "520100", "160200", 5_000L);
        String chainBefore = e.ledgerHead.get();
        var renamed = ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange("Office rent (renamed)", null, null, null, null), "ada");
        assertEquals("Office rent (renamed)", renamed.name());
        assertEquals(chainBefore, e.ledgerHead.get(), "changing the master never touches the posted journals");
        assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(" ", null, null, null, null), "ada"));
        assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, "NO_SUCH_LINE", null, null, null), "ada"));
        assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("999999", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange("x", null, null, null, null), "ada"));
        // a reconciliation account cannot be blocked
        var ex = assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("150100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, false, null), "ada"));
        assertTrue(ex.getMessage().contains("reconciliation account"));
        // the deletion flag needs a blocked account
        assertTrue(assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, null, true), "ada")).getMessage().contains("blocked"));
        // an account with a balance cannot be flagged
        ledger.updateAccount("520100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, false, null), "ada");
        assertTrue(assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> ledger.updateAccount("520100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, null, true), "ada")).getMessage().contains("balance"));
        // a blocked account refuses postings; an unused one can be blocked and flagged; unblocking clears the flag
        assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> e.journal("2026-05-03", "520100", "160200", 100L));
        ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, false, true), "ada");
        assertTrue(store.deletionFlagged().contains("550100"));
        assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> e.journal("2026-05-03", "550100", "160200", 100L));
        ledger.updateAccount("550100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange(null, null, null, true, null), "ada");
        assertTrue(!store.deletionFlagged().contains("550100"));
        e.journal("2026-05-03", "550100", "160200", 100L);
        assertTrue(store.accounts().stream().anyMatch(a -> a.code().equals("550100")), "no account is ever deleted");
    }

    // ---- FI-002 -----------------------------------------------------------------------------------------------------------------------

    @Test void aLegacyOrGroupAccountNumberResolvesToTheOperationalAccountAndUnknownOnesAreRefused() {
        A1Env e = A1Env.inMemory();
        var svc = new com.alphaxine.alphavyne.fi.internal.service.AccountAliasService(e.p.records(), e.fiEnv.store);
        e.refs.create("fi", FiA1.ACCOUNT_ALIAS, new Change("OLD-4010", true, m("chart", "LEGACY", "account", "410200")), e.user);
        e.refs.create("fi", FiA1.ACCOUNT_ALIAS, new Change("G-2201", true, m("chart", "GROUP", "account", "220100")), e.user);
        assertEquals("410200", svc.resolve("LEGACY", "old-4010").get("account"));
        assertEquals("220100", svc.resolve(null, "G-2201").get("account"));
        assertEquals("160200", svc.resolve(null, "160200").get("account"), "an operational number resolves to itself");
        assertThrows(PlatformException.NotFound.class, () -> svc.resolve("GROUP", "OLD-4010"));
        assertThrows(PlatformException.NotFound.class, () -> svc.resolve("LEGACY", "NOPE"));
        assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.ACCOUNT_ALIAS, new Change("BAD-1", true, m("chart", "LEGACY", "account", "999999")), e.user));
        e.refs.update("fi", FiA1.ACCOUNT_ALIAS, "OLD-4010", new Change("OLD-4010", false, null), e.user);
        assertThrows(PlatformException.NotFound.class, () -> svc.resolve("LEGACY", "OLD-4010"));
        e.fiEnv.ledger.updateAccount("220100", new com.alphaxine.alphavyne.fi.internal.service.LedgerService.AccountChange("AP control", null, null, null, null), "ada");
        assertEquals("AP control", svc.resolve(null, "G-2201").get("name"));
    }

    // ---- FI-092 and FI-095 ------------------------------------------------------------------------------------------------------------

    private Doc statement(A1Env e, String account, String date, long opening, long closing, String text) {
        return e.create("fi", FiDocTypes.BANKSTMT, m("companyCode", "1000", "bankAccount", account, "statementDate", date, "currency", "INR", "openingBalance", opening, "closingBalance", closing, "statementText", text), null);
    }

    private Doc stmtAct(A1Env e, Doc s, String action) { return e.engine.transition("fi", FiDocTypes.BANKSTMT, s.number(), action, Map.of(), e.user); }

    @Test void theBankAccountMasterIsRequiredOnlyWhenSwitchedOnAndValidatesItsOwnData() {
        A1Env e = A1Env.inMemory();
        statement(e, "160200", "2026-12-01", 0L, 100L, "2026-11-30,R,x,1.00");   // flag off: accepted as before
        e.p.config().values.put(FiA1.CFG_BANK_REQUIRE_MASTER, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> statement(e, "160200", "2026-12-02", 0L, 100L, "2026-11-30,R,x,1.00")).getMessage().contains("not a bank account"));
        e.refs.create("fi", FiA1.HOUSE_BANK, new Change("HB1", true, m("name", "Demo Bank")), e.user);
        Map<String, Object> acct = m("houseBank", "HB1", "companyCode", "1000", "glAccount", "160200", "accountNumber", "DEMO-0001", "currency", "INR", "accountType", "CURRENT");
        e.refs.create("fi", FiA1.BANK_ACCOUNT, new Change("BA1", true, acct), e.user);
        statement(e, "160200", "2026-12-02", 0L, 100L, "2026-11-30,R,x,1.00");
        assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.BANK_ACCOUNT, new Change("BA2", true, m("houseBank", "HB1", "companyCode", "1000", "glAccount", "160200", "accountNumber", "DEMO-0002", "currency", "INR")), e.user));   // one account per G/L account
        assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.BANK_ACCOUNT, new Change("BA3", true, m("houseBank", "NOPE", "companyCode", "1000", "glAccount", "160300", "accountNumber", "DEMO-0003", "currency", "INR")), e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.BANK_ACCOUNT, new Change("BA4", true, m("houseBank", "HB1", "companyCode", "1000", "glAccount", "410200", "accountNumber", "DEMO-0004", "currency", "INR")), e.user));   // an income account is no bank
        e.p.config().values.put(FiA1.CFG_IFSC_PATTERN, "[A-Z]{4}0[A-Z0-9]{6}");
        assertThrows(PlatformException.Invalid.class, () -> e.refs.create("fi", FiA1.HOUSE_BANK, new Change("HB2", true, m("name", "Other bank", "ifsc", "bad")), e.user));
        e.refs.create("fi", FiA1.HOUSE_BANK, new Change("HB3", true, m("name", "Third bank", "ifsc", "DEMO0000001")), e.user);
        e.refs.create("fi", FiA1.BANK_ACCOUNT, new Change("BA6", true, m("houseBank", "HB3", "companyCode", "1000", "glAccount", "160300", "accountNumber", "DEMO-0006", "currency", "INR")), e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> statement(e, "160100", "2026-12-02", 0L, 100L, "2026-11-30,R,x,1.00")).getMessage().contains("not a bank account"));
    }

    @Test void extendedMatchingParksRuleAndOwnTransferLinesAndNeverPostsOrMatchesADocument() {
        A1Env e = A1Env.inMemory();
        e.refs.create("fi", FiA1.BANK_MATCH_RULE, new Change("PAYROLL1", true, m("name", "Payroll batch", "contains", "salary batch", "category", "PAYROLL", "reason", "payroll run paid from the bank", "direction", "OUT")), e.user);
        Doc a = statement(e, "160200", "2026-12-10", 1_000_000L, 800_000L, "2026-12-09,TRF1,Transfer to FD,-1000.00\n2026-12-09,SAL,SALARY BATCH Dec,-2000.00\n2026-12-09,MISC,Unknown credit,1000.00");
        Doc b = statement(e, "160300", "2026-12-10", 0L, 100_000L, "2026-12-10,TRF1,Transfer from current,1000.00");
        stmtAct(e, a, "import"); stmtAct(e, b, "import");
        String head = e.ledgerHead.get();
        Doc plain = stmtAct(e, a, "automatch");
        assertTrue(((List<?>) plain.data().get("stmtLines")).stream().allMatch(l -> "OPEN".equals(((Map<?, ?>) l).get("status"))), "flag off: nothing is parked");
        e.p.config().values.put(FiA1.CFG_BANK_EXTENDED, true); e.p.config().values.put("fi.bank.match_days", 3L);
        Doc ext = stmtAct(e, a, "automatch");
        List<?> ls = (List<?>) ext.data().get("stmtLines");
        assertEquals("PARKED", ((Map<?, ?>) ls.get(0)).get("status")); assertTrue(String.valueOf(((Map<?, ?>) ls.get(0)).get("reason")).contains("Own transfer"));
        assertEquals("PARKED", ((Map<?, ?>) ls.get(1)).get("status")); assertTrue(String.valueOf(((Map<?, ?>) ls.get(1)).get("reason")).contains("PAYROLL"));
        assertEquals("OPEN", ((Map<?, ?>) ls.get(2)).get("status"), "a line no rule explains stays open");
        assertEquals(head, e.ledgerHead.get(), "matching never posts");
    }
}
