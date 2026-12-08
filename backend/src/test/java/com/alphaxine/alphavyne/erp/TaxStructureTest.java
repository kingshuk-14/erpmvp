package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.TaxApi;
import com.alphaxine.alphavyne.fi.api.TaxProvider;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.TaxProviderService;
import com.alphaxine.alphavyne.fi.internal.service.TaxService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Tax structure (FI-008, FI-009, MM-012, MM-013, SD-005, SD-006): jurisdiction-neutral tax codes and rules entered as configuration, calculation from configured rules only,
 * tax lines on billing and vendor invoices behind a setting that defaults to the typed-amount behaviour, provider requests that are only recorded, and manual capture of inbound
 * tax documents. The rates below are arbitrary TEST numbers, not tax rates of any country.
 */
class TaxStructureTest {
    static final class Fx {
        final FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        final SalesExtEnv e;
        final P2pEnv.FakeConfig cfg;
        final String customer, vendor, goods, po;

        Fx() {
            e = new SalesExtEnv(ErpEnv.inMemoryParts(fi));
            e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
            cfg = (P2pEnv.FakeConfig) e.p.config();
            customer = e.partner("CUSTOMER"); vendor = e.partner("VENDOR"); goods = e.material("Widget", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc p = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L)));
            po = p.number();
            e.act("mm", MmDocTypes.PO, po, "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po, "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
        }

        void code(String code, String direction) { e.refs.create("fi", FiTax.TAX_CODE, new ReferenceService.Change(code, true, Map.of("name", "Test code " + code, "direction", direction)), e.user); }

        Doc rule(String id, String code, String component, long bp, String from, String to, String company, String key) {
            Map<String, Object> m = ErpEnv.m("taxCode", code, "component", component, "rateBp", bp, "validFrom", from);
            if (to != null) m.put("validTo", to);
            if (company != null) m.put("companyCode", company);
            if (key != null) m.put("determinationKey", key);
            return e.refs.create("fi", FiTax.TAX_RULE, new ReferenceService.Change(id, true, m), e.user);
        }

        /** TC1 (both directions): component A 2.50% posting under key T-A, component B 0.75% under the code itself. Arbitrary test numbers. */
        void standardRules() {
            code("TC1", FiTax.BOTH);
            rule("R1", "TC1", "A", 250, "2026-01-01", null, null, "T-A");
            rule("R2", "TC1", "B", 75, "2026-01-01", null, null, null);
        }

        void engine(boolean on) { cfg.values.put(FiTax.CFG_ENGINE, on); }

        void routeTaxKeyToOwnAccounts() {
            fi.determination.createRule(new DeterminationService.RuleRequest("SALES_BILLING", "OUTPUT_TAX", "*", "*", "*", "*", "T-A", "230200", "test: component A output"), "test");
            fi.determination.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "INPUT_TAX", "*", "*", "*", "*", "T-A", "170200", "test: component A input"), "test");
        }

        Doc deliveredBillingDraft(Object taxCode, Object typedTax) {
            Doc o = e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA")));
            e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user);
            Doc dl = e.sdFlows.deliveryFromOrder(o.number(), null, null, e.user);
            e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", e.user);
            Map<String, Object> line = ErpEnv.m("dlLine", 1L, "qty", 10L);
            if (taxCode != null) line.put("taxCode", taxCode);
            if (typedTax != null) line.put("taxAmount", typedTax);
            return e.create("sd", SdDocTypes.BILLING, ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-19"), List.of(line));
        }

        Doc invoiceDraft(String number, Object taxCode, long gross) {
            Map<String, Object> line = ErpEnv.m("poLine", 1L, "qty", 100L, "unitPrice", 4_000L);
            if (taxCode != null) line.put("taxCode", taxCode);
            return e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po, "vendor", vendor, "invoiceNumber", number, "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", gross), List.of(line));
        }

        TaxService tax() { return e.taxService; }
    }

    private static String message(Throwable t) { return t.getMessage() == null ? "" : t.getMessage(); }

    // ---- the structure ships empty -------------------------------------------------------------------------------------------------------------

    @Test
    void nothingShipsAndACalculationWithoutConfiguredRulesIsRefused() {
        Fx f = new Fx();
        assertTrue(f.e.refs.list("fi", FiTax.TAX_CODE, f.e.user).isEmpty(), "no tax code ships");
        assertTrue(f.e.refs.list("fi", FiTax.TAX_RULE, f.e.user).isEmpty(), "no tax rule (rate) ships");
        assertEquals("INFO", f.tax().check().get(0).severity());
        assertFalse(f.tax().enabled("1000"), "the engine is off by default");
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "ANY", LocalDate.parse("2026-11-19"), 1_000, FiTax.OUTPUT))).contains("not configured"));
        f.code("EMPTY", FiTax.OUTPUT);
        String m = message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "EMPTY", LocalDate.parse("2026-11-19"), 1_000, FiTax.OUTPUT)));
        assertTrue(m.contains("No tax rule is configured") && m.contains("A-17"), m);
        assertEquals("WARNING", f.tax().check().stream().filter(x -> x.subject().equals("EMPTY")).findFirst().orElseThrow().severity(), "a code without a rule is reported");
    }

    @Test
    void calculationUsesOnlyTheRulesValidOnTheDateForTheCompanyAndRoundsPerComponent() {
        Fx f = new Fx();
        f.standardRules();
        TaxApi.Calculation c = f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 100_000, FiTax.OUTPUT);
        assertEquals(2_500 + 750, c.taxMinor());
        assertEquals(List.of("R1", "R2"), c.components().stream().map(TaxApi.Component::rule).toList());
        assertEquals(List.of("T-A", "TC1"), c.components().stream().map(TaxApi.Component::determinationKey).toList(), "the key defaults to the tax code");
        // rounding: 333 x 2.50% = 8.325 -> 8; 333 x 0.75% = 2.4975 -> 2 (HALF_UP); UP gives 9 and 3
        assertEquals(8 + 2, f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 333, FiTax.OUTPUT).taxMinor());
        f.cfg.values.put(FiTax.CFG_ROUNDING, "UP");
        assertEquals(9 + 3, f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 333, FiTax.OUTPUT).taxMinor());
        f.cfg.values.put(FiTax.CFG_ROUNDING, "SIDEWAYS");
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 333, FiTax.OUTPUT))).contains(FiTax.CFG_ROUNDING));
        f.cfg.values.put(FiTax.CFG_ROUNDING, "HALF_UP");
        // before the validity: refused, never a default
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "TC1", LocalDate.parse("2025-12-31"), 100, FiTax.OUTPUT))).contains("No tax rule"));
        // a rule with its own validity and company: another company is not covered, a later date uses the successor
        f.code("TC2", FiTax.OUTPUT);
        f.rule("S1", "TC2", "X", 100, "2026-01-01", "2026-06-30", "1000", null);
        f.rule("S2", "TC2", "X", 200, "2026-07-01", null, "1000", null);
        assertEquals(1_000, f.tax().calculate("1000", "TC2", LocalDate.parse("2026-06-30"), 100_000, FiTax.OUTPUT).taxMinor());
        assertEquals(2_000, f.tax().calculate("1000", "TC2", LocalDate.parse("2026-07-01"), 100_000, FiTax.OUTPUT).taxMinor());
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("2000", "TC2", LocalDate.parse("2026-07-01"), 100, FiTax.OUTPUT))).contains("No tax rule"));
        // an explicit zero rate is a rate
        f.code("ZERO", FiTax.OUTPUT);
        f.rule("Z1", "ZERO", "X", 0, "2026-01-01", null, null, null);
        assertEquals(0, f.tax().calculate("1000", "ZERO", LocalDate.parse("2026-11-19"), 100_000, FiTax.OUTPUT).taxMinor());
        // direction
        f.code("INONLY", FiTax.INPUT);
        f.rule("I1", "INONLY", "X", 100, "2026-01-01", null, null, null);
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "INONLY", LocalDate.parse("2026-11-19"), 100, FiTax.OUTPUT))).contains("INPUT"));
    }

    @Test
    void overlappingRulesAreRefusedAndReportedByTheCheck() {
        Fx f = new Fx();
        f.standardRules();
        f.rule("R3", "TC1", "A", 300, "2026-06-01", null, null, "T-A");   // overlaps R1 (same code, component, jurisdiction)
        String m = message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 100_000, FiTax.OUTPUT)));
        assertTrue(m.contains("R1") && m.contains("R3"), m);
        assertTrue(f.tax().check().stream().anyMatch(x -> x.severity().equals("ERROR") && x.message().contains("overlap")));
        f.e.refs.update("fi", FiTax.TAX_RULE, "R1", new ReferenceService.Change("R1", false, null), f.e.user);   // switching one off resolves it
        assertEquals(3_000 + 750, f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 100_000, FiTax.OUTPUT).taxMinor(), "R3 (3.00%) and R2 (0.75%) now apply");
    }

    @Test
    void referenceDataIsValidatedAndAudited() {
        Fx f = new Fx();
        f.code("TC1", FiTax.BOTH);
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.rule("BAD", "NOPE", "A", 1, "2026-01-01", null, null, null))).contains("not an active TAX_CODE"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiTax.TAX_RULE, new ReferenceService.Change("BAD2", true, Map.of("taxCode", "TC1", "component", "A", "rateBp", "2.5", "validFrom", "2026-01-01")), f.e.user), "a rate is a whole number of basis points");
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiTax.TAX_CODE, new ReferenceService.Change("BAD3", true, Map.of("name", "x", "direction", "SIDEWAYS")), f.e.user));
        f.rule("OK1", "TC1", "A", 100, "2026-01-01", null, null, "bad key with spaces");
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.tax().calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 100, FiTax.OUTPUT))).contains("account-determination value"));
        assertTrue(f.tax().check().stream().anyMatch(x -> x.subject().equals("OK1") && x.severity().equals("ERROR")));
    }

    // ---- billing -------------------------------------------------------------------------------------------------------------------------------

    @Test
    void withTheEngineOffBillingKeepsTheTypedTaxAndRefusesATaxCode() {
        Fx f = new Fx();
        f.standardRules();
        Doc typed = f.deliveredBillingDraft(null, 777L);
        assertEquals(777L, Data.lng(typed.data(), "tax"), "typed tax as before");
        assertEquals(100_000L + 777L, typed.amount());
        String m = message(assertThrows(PlatformException.Invalid.class, () -> f.deliveredBillingDraft("TC1", null)));
        assertTrue(m.contains("switched off") && m.contains(FiTax.CFG_ENGINE), m);
    }

    @Test
    void withTheEngineOnBillingCalculatesFromRulesPostsPerKeyAndRefusesWhenNoRuleExists() {
        Fx f = new Fx();
        f.standardRules();
        f.code("NORULE", FiTax.OUTPUT);
        f.routeTaxKeyToOwnAccounts();
        f.engine(true);
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.deliveredBillingDraft("NORULE", null))).contains("No tax rule"), "refused, never guessed");
        Doc b = f.deliveredBillingDraft("TC1", 5L);   // the typed amount is replaced by the calculation
        assertEquals(3_250L, Data.lng(b.data(), "tax"));
        assertEquals(103_250L, b.amount());
        @SuppressWarnings("unchecked") List<Map<String, Object>> comps = (List<Map<String, Object>>) Data.lines(b.data()).get(0).get("taxComponents");
        assertEquals(2, comps.size());
        Doc posted = f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user);
        assertEquals("POSTED", posted.status());
        assertEquals(-2_500L, LedgerProbe.balance(f.e, "230200"), "component A went to the account selected by determination key T-A");
        assertEquals(-750L, LedgerProbe.balance(f.e, "230100"), "component B went to the default output tax account");
        f.e.engine.transition("sd", SdDocTypes.BILLING, b.number(), "cancel", Map.of("reason", "test"), f.e.user);
        assertEquals(0L, LedgerProbe.balance(f.e, "230200"));
        assertEquals(0L, LedgerProbe.balance(f.e, "230100"));
        // a line without a tax code still takes the typed amount while the engine is on
        Doc typed = f.deliveredBillingDraft(null, 321L);
        assertEquals(321L, Data.lng(typed.data(), "tax"));
        f.e.act("sd", SdDocTypes.BILLING, typed.number(), "post", f.e.user);
        assertEquals(-321L, LedgerProbe.balance(f.e, "230100"));
    }

    // ---- vendor invoices -----------------------------------------------------------------------------------------------------------------------

    @Test
    void vendorInvoicesCalculateInputTaxFromRulesOnlyWhenEnabled() {
        Fx f = new Fx();
        f.standardRules();
        f.routeTaxKeyToOwnAccounts();
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.invoiceDraft("V-1", "TC1", 413_000L))).contains("switched off"));
        Doc plain = f.invoiceDraft("V-0", null, 400_000L);   // as before: no tax, no tax code
        assertEquals(0L, Data.lng(plain.data(), "grossAmount") - 400_000L);
        f.engine(true);
        // the total as printed must agree with the lines plus the calculated tax
        assertTrue(message(assertThrows(PlatformException.Invalid.class, () -> f.e.act("mm", MmDocTypes.IV, f.invoiceDraft("V-2", "TC1", 400_000L).number(), "post", f.e.user))).contains("does not equal"));
        Doc iv = f.invoiceDraft("V-3", "TC1", 413_000L);
        assertEquals(13_000L, Data.lng(Data.lines(iv.data()).get(0), "taxAmount"));
        assertEquals("POSTED", f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user).status());
        assertEquals(10_000L, LedgerProbe.balance(f.e, "170200"), "component A input tax by determination key");
        assertEquals(3_000L, LedgerProbe.balance(f.e, "170100"), "component B input tax at the default account");
    }

    // ---- provider SPIs -------------------------------------------------------------------------------------------------------------------------

    @Test
    void everyProviderRequestIsRecordedAsNotTransmittedAndNothingIsOfferedWhileTransmissionIsOff() {
        Fx f = new Fx();
        for (String kind : FiTax.KINDS) {
            Doc r = f.e.engine.create("fi", FiTax.TAXREQ, ErpEnv.m("providerKind", kind, "operation", "SUBMIT", "companyCode", "1000", "relatedKind", "SD_BILLING", "relatedNumber", "BL-1", "delivery", "SENT"), null, f.e.user);
            assertEquals("RECORDED", r.status());
            boolean placeholder = !FiTax.KIND_RETURN_FILING.equals(kind);
            assertEquals(placeholder ? FiTax.NOT_CONFIGURED : FiTax.NOT_TRANSMITTED, Data.str(r.data(), "delivery"), "a client cannot claim SENT");
            assertTrue(Data.str(r.data(), "result").contains(placeholder ? "A-17" : "switched off"), Data.str(r.data(), "result"));
            assertFalse(Data.str(r.data(), "result").contains("[reference "), "never a reference number");
        }
        f.cfg.values.put(FiTax.CFG_TRANSMISSION, true);
        Doc again = f.e.engine.create("fi", FiTax.TAXREQ, ErpEnv.m("providerKind", FiTax.KIND_EINVOICE, "operation", "SUBMIT", "companyCode", "1000"), null, f.e.user);
        assertEquals(FiTax.NOT_CONFIGURED, Data.str(again.data(), "delivery"));
        assertTrue(Data.str(again.data(), "result").startsWith("NOT_CONFIGURED") && Data.str(again.data(), "result").contains("A-17"), "the shipped adapter is a placeholder: " + Data.str(again.data(), "result"));
        Doc retried = f.e.engine.transition("fi", FiTax.TAXREQ, again.number(), "retry", Map.of(), f.e.user);
        assertEquals(FiTax.NOT_CONFIGURED, Data.str(retried.data(), "delivery"));
        assertTrue(Data.str(retried.data(), "summary").contains("operation=SUBMIT"), "the summary is neutral text, not a statutory payload");
    }

    @Test
    void anAdapterIsOnlyCalledWhenTransmissionIsOnAndItsFailureIsRecorded() {
        Fx f = new Fx();
        List<String> calls = new ArrayList<>();
        TaxProvider ok = new TaxProvider() {
            @Override public String kind() { return FiTax.KIND_EWAYBILL; }
            @Override public String name() { return "fake"; }
            @Override public Result submit(Request r) { calls.add(r.requestNumber()); return new Result(true, "REF-1", "accepted by the fake"); }
        };
        TaxProvider boom = new TaxProvider() {
            @Override public String kind() { return FiTax.KIND_RETURN_FILING; }
            @Override public String name() { return "boom"; }
            @Override public Result submit(Request r) { throw new IllegalStateException("portal unreachable"); }
        };
        TaxProviderService svc = new TaxProviderService(List.of(ok, boom), f.cfg);
        Doc d = new Doc(0, FiTax.TAXREQ, "TQ-1", "1000", "RECORDED", null, null, null, 0, ErpEnv.m("providerKind", FiTax.KIND_EWAYBILL, "operation", "SUBMIT"), "u", java.time.Instant.EPOCH, "u", java.time.Instant.EPOCH, 0);
        assertEquals(FiTax.NOT_TRANSMITTED, Data.str(svc.attempt(d).data(), "delivery"));
        assertTrue(calls.isEmpty(), "default-deny: the adapter was not offered the request");
        f.cfg.values.put(FiTax.CFG_TRANSMISSION, true);
        Doc sent = svc.attempt(d);
        assertEquals(FiTax.SENT, Data.str(sent.data(), "delivery"));
        assertEquals(List.of("TQ-1"), calls);
        Doc failed = svc.attempt(d.put("providerKind", FiTax.KIND_RETURN_FILING));
        assertEquals(FiTax.FAILED, Data.str(failed.data(), "delivery"));
        assertTrue(Data.str(failed.data(), "result").contains("portal unreachable"));
        Doc none = svc.attempt(d.put("providerKind", FiTax.KIND_EINVOICE));
        assertEquals(FiTax.NOT_CONFIGURED, Data.str(none.data(), "delivery"), "no adapter for the kind: recorded only, explained");
        assertTrue(Data.str(none.data(), "result").startsWith("NO_ADAPTER") && Data.str(none.data(), "result").contains("A-17"));
    }

    // ---- inbound capture and reconciliation ------------------------------------------------------------------------------------------------------

    private static Doc capture(Fx f, String supplierDoc, long net, long tax) {
        return f.e.engine.create("fi", FiTax.TAXINBOUND, ErpEnv.m("companyCode", "1000", "documentType", "EWAYBILL", "portalReference", "anything-as-received 123", "supplier", f.vendor, "supplierDocument", supplierDoc,
                "docDate", "2026-11-19", "currency", "INR", "netAmount", net, "taxAmount", tax, "reconcileResult", "MATCHED"), null, f.e.user);
    }

    @Test
    void inboundDocumentsAreCapturedByHandAndReconciledWithTheBooksWithoutAnyPortalValidation() {
        Fx f = new Fx();
        f.standardRules();
        f.engine(true);
        Doc c = capture(f, "V-9", 400_000L, 13_000L);
        assertEquals("CAPTURED", c.status());
        assertEquals(null, c.data().get("reconcileResult"), "the result fields are set only by the actions");
        Doc none = f.e.act("fi", FiTax.TAXINBOUND, c.number(), "reconcile", f.e.user);
        assertEquals("NOT_IN_BOOKS", Data.str(none.data(), "reconcileResult"));
        Doc iv = f.invoiceDraft("V-9", "TC1", 413_000L);
        Doc matched = f.e.act("fi", FiTax.TAXINBOUND, c.number(), "reconcile", f.e.user);
        assertEquals("MISMATCH", Data.str(matched.data(), "reconcileResult"), "a draft invoice is not posted");
        assertTrue(Data.str(matched.data(), "differences").contains("not posted"));
        f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user);
        Doc ok = f.e.act("fi", FiTax.TAXINBOUND, c.number(), "reconcile", f.e.user);
        assertEquals("MATCHED", Data.str(ok.data(), "reconcileResult"));
        assertEquals(iv.number(), Data.str(ok.data(), "matchedNumber"));
        // a different tax amount is a mismatch with the difference spelled out; a tolerance setting absorbs small ones
        Doc off = capture(f, "V-9", 400_000L, 12_999L);
        Doc mism = f.e.act("fi", FiTax.TAXINBOUND, off.number(), "reconcile", f.e.user);
        assertEquals("MISMATCH", Data.str(mism.data(), "reconcileResult"));
        assertTrue(Data.str(mism.data(), "differences").contains("Tax amount: captured 12999, booked 13000"), Data.str(mism.data(), "differences"));
        f.cfg.values.put(FiTax.CFG_RECON_TOLERANCE, 1L);
        assertEquals("MATCHED", Data.str(f.e.act("fi", FiTax.TAXINBOUND, off.number(), "reconcile", f.e.user).data(), "reconcileResult"));
        // manual match and waive need their reasons
        Doc other = capture(f, "UNKNOWN-1", 100L, 10L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("fi", FiTax.TAXINBOUND, other.number(), "match", Map.of("matchedKind", "MM_IV", "matchedNumber", "X"), f.e.user), "a reason is required");
        Doc man = f.e.engine.transition("fi", FiTax.TAXINBOUND, other.number(), "match", Map.of("matchedKind", "MM_IV", "matchedNumber", "X", "note", "Checked on paper"), f.e.user);
        assertEquals("MANUAL_MATCH", Data.str(man.data(), "reconcileResult"));
        Doc w = capture(f, "UNKNOWN-2", 100L, 10L);
        assertEquals("WAIVED", f.e.engine.transition("fi", FiTax.TAXINBOUND, w.number(), "waive", Map.of("reason", "Below threshold"), f.e.user).status());
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("fi", FiTax.TAXINBOUND, w.number(), "reconcile", f.e.user), "a waived document is closed");
    }

    @Test
    void theNewObjectsHaveTheirOwnPermissions() {
        List<String> codes = new ArrayList<>();
        new FiDocTypes().docTypes().stream().filter(t -> t.kind().equals(FiTax.TAXREQ) || t.kind().equals(FiTax.TAXINBOUND)).forEach(t -> t.permissions().forEach(p -> codes.add(p.code())));
        new FiDocTypes().refKinds().stream().filter(k -> k.kind().equals(FiTax.TAX_CODE) || k.kind().equals(FiTax.TAX_RULE)).forEach(k -> { codes.add(k.readPermission()); codes.add(k.updatePermission()); });
        for (String p : new String[] {"fi.taxreq.read", "fi.taxreq.create", FiTax.P_TAXREQ_RETRY, "fi.taxinbound.read", FiTax.P_TAXINBOUND_RECONCILE, FiTax.P_TAXINBOUND_MATCH, FiTax.P_TAXINBOUND_WAIVE, "fi.taxcode.update", "fi.taxrule.update"}) assertTrue(codes.contains(p), p);
    }
}
