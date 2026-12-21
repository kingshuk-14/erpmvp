package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.GstApi;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.GstReportService;
import com.alphaxine.alphavyne.fi.internal.service.GstStatusService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A-1303 GST determination and invoice layout. Every state code, HSN/SAC, rate, rule and key below is an arbitrary TEST value loaded through the same reference-data path the customer
 * uses; none of it is a statutory value and none is in the product.
 */
class A2GstTest {
    static String gstin(String state) {
        String base = state + "ABCDE1234F1Z";
        for (char c : "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray()) if (IdentifierChecks.gstinProblem(base + c) == null) return base + c;
        throw new IllegalStateException("no check character");
    }

    static final class Fx {
        final TaxStructureTest.Fx t = new TaxStructureTest.Fx();
        final SalesExtEnv e = t.e;
        final String unreg = e.partner("CUSTOMER"), otherVendor = e.partner("VENDOR");

        Doc ref(String kind, String code, Map<String, Object> m) { return e.refs.create("fi", kind, new ReferenceService.Change(code, true, m), e.user); }

        /** The complete test configuration: states 11 and 22, our registration in 11, HSN H1 -> tax code GSTX with an INTRA pair (2.5% + 2.5%) and an INTER single (5%). */
        void load() {
            ref(FiGst.GST_STATE, "11", Map.of("name", "Test state one"));
            ref(FiGst.GST_STATE, "22", Map.of("name", "Test state two"));
            ref(FiGst.GST_REGISTRATION, "REG1", ErpEnv.m("companyCode", "1000", "stateCode", "11", "gstin", gstin("11"), "registrationType", "REGD", "legalName", "Test Supplier Pvt Ltd", "address", "1 Test Road", "validFrom", "2026-01-01"));
            ref(FiGst.GST_PARTY, t.customer, ErpEnv.m("stateCode", "11", "gstin", gstin("11"), "registrationType", "REGD"));
            ref(FiGst.GST_PARTY, unreg, ErpEnv.m("stateCode", "22", "registrationType", "UNREG"));
            ref(FiGst.GST_PARTY, t.vendor, ErpEnv.m("stateCode", "22", "gstin", gstin("22"), "registrationType", "REGD"));
            ref(FiGst.GST_PARTY, otherVendor, ErpEnv.m("stateCode", "22", "registrationType", "UNREG"));
            ref(FiGst.GST_HSN, "H1", Map.of("description", "Test goods"));
            ref(FiGst.GST_ITEM, t.goods, Map.of("hsn", "H1"));
            t.code("GSTX", FiTax.BOTH);
            rule("RA", "CompA", 250, "INTRA", "K-A", "K-A-NC", "K-A-BL", "K-A-RCM");
            rule("RB", "CompB", 250, "INTRA", "K-B", "K-B-NC", "K-B-BL", "K-B-RCM");
            rule("RC", "CompC", 500, "INTER", "K-C", "K-C-NC", "K-C-BL", "K-C-RCM");
            ref(FiGst.GST_HSN_TAX, "HT1", ErpEnv.m("hsn", "H1", "taxCode", "GSTX", "validFrom", "2026-01-01"));
            ref(FiGst.GST_POS_RULE, "P-OUT", ErpEnv.m("priority", 10L, "direction", "OUTPUT", "placeBasis", "RECIPIENT_STATE", "validFrom", "2026-01-01"));
            ref(FiGst.GST_POS_RULE, "P-IN", ErpEnv.m("priority", 10L, "direction", "INPUT", "placeBasis", "RECIPIENT_STATE", "validFrom", "2026-01-01"));
            ref(FiGst.GST_ITC_RULE, "ITC1", ErpEnv.m("priority", 100L, "status", "ELIGIBLE", "reason", "test default rule", "validFrom", "2026-01-01"));
            ref(FiGst.GST_RCM_RULE, "RCM1", ErpEnv.m("partyRegType", "UNREG", "reason", "test: unregistered vendor", "validFrom", "2026-01-01"));
            for (String k : new String[] {"K-A", "K-B", "K-C"}) {
                t.fi.determination.createRule(new DeterminationService.RuleRequest("SALES_BILLING", "OUTPUT_TAX", "*", "*", "*", "*", k, k.equals("K-A") ? "230200" : "230100", "test"), "test");
                t.fi.determination.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "INPUT_TAX", "*", "*", "*", "*", k, k.equals("K-A") ? "170200" : "170100", "test"), "test");
                t.fi.determination.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "INPUT_TAX", "*", "*", "*", "*", k + "-NC", "550400", "test: not creditable"), "test");
                t.fi.determination.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "INPUT_TAX", "*", "*", "*", "*", k + "-BL", "550400", "test: blocked"), "test");
                t.fi.determination.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "RCM_LIABILITY", "*", "*", "*", "*", k + "-RCM", "230200", "test: reverse charge liability"), "test");
            }
        }

        void rule(String id, String comp, long bp, String applies, String key, String nc, String bl, String rcm) {
            ref(FiTax.TAX_RULE, id, ErpEnv.m("taxCode", "GSTX", "component", comp, "rateBp", bp, "validFrom", "2026-01-01", "determinationKey", key, "appliesTo", applies, "itcIneligibleKey", nc, "itcBlockedKey", bl, "rcmLiabilityKey", rcm));
        }

        void sign() {
            t.cfg.values.put(FiGst.CFG_ENABLED, true);
            t.cfg.values.put(FiGst.CFG_SIGNED, true);
            t.cfg.values.put(FiGst.CFG_SIGNED_BY, "Test Adviser");
            t.cfg.values.put(FiGst.CFG_SIGNED_ON, "2026-11-01");
        }

        Doc bill(String customer, Object... extra) {
            Doc o = e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", t.goods, "qty", 10L, "uom", "EA")));
            e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user);
            Doc dl = e.sdFlows.deliveryFromOrder(o.number(), null, null, e.user);
            e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", e.user);
            return e.create("sd", SdDocTypes.BILLING, ErpEnv.m(concat(new Object[] {"companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-19"}, extra)), List.of(ErpEnv.m("dlLine", 1L, "qty", 10L)));
        }

        static Object[] concat(Object[] a, Object[] b) { Object[] r = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, r, a.length, b.length); return r; }

        Doc post(Doc b) { return e.act("sd", SdDocTypes.BILLING, b.number(), "post", e.user); }

        Doc ivDraft(String vendor, String no, long gross, Object... extra) {
            Map<String, Object> h = ErpEnv.m(concat(new Object[] {"companyCode", "1000", "po", t.po, "vendor", vendor, "invoiceNumber", no, "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", gross}, extra));
            return e.create("mm", MmDocTypes.IV, h, List.of(ErpEnv.m("poLine", 1L, "qty", 100L, "unitPrice", 4_000L)));
        }

        long bal(String acct) { return LedgerProbe.balance(e, acct); }
        List<Doc> register() { return e.p.records().of("fi").list(RecordStore.Query.of(FiGst.GSTREG).limit(1000)); }
    }

    static String msg(Throwable t) { return t.getMessage() == null ? "" : t.getMessage(); }

    @Test void nothingShipsTheSwitchIsOffAndTheStatusSaysSo() {
        Fx f = new Fx();
        for (String k : List.of(FiGst.GST_STATE, FiGst.GST_REGISTRATION, FiGst.GST_PARTY, FiGst.GST_HSN, FiGst.GST_HSN_TAX, FiGst.GST_ITEM, FiGst.GST_POS_RULE, FiGst.GST_RCM_RULE, FiGst.GST_ITC_RULE)) assertTrue(f.e.refs.list("fi", k, f.e.user).isEmpty(), k + " ships empty");
        assertFalse(f.e.gstService.enabled("1000"));
    }

    @Test void determinationRefusesWhileSwitchedOffAndWhileTheRulesAreNotSigned() {
        Fx f = new Fx();
        f.load();
        GstApi.Request r = new GstApi.Request("1000", FiTax.OUTPUT, LocalDate.parse("2026-11-19"), f.t.customer, null, false, null, null, null, null, List.of(new GstApi.LineIn(1, f.t.goods, null, null, 100_000)));
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.e.gstService.determine(r))).contains("switched off"));
        f.t.cfg.values.put(FiGst.CFG_ENABLED, true);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.e.gstService.determine(r))).contains("not signed off"));
        f.t.cfg.values.put(FiGst.CFG_SIGNED, true);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.e.gstService.determine(r))).contains("not signed off"), "name and date are required with the flag");
        f.t.cfg.values.put(FiGst.CFG_SIGNED_BY, "Test Adviser");
        f.t.cfg.values.put(FiGst.CFG_SIGNED_ON, "2027-01-01");
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.e.gstService.determine(r))).contains("future"));
        f.t.cfg.values.put(FiGst.CFG_SIGNED_ON, "2026-11-01");
        assertEquals(5_000L, f.e.gstService.determine(r).taxMinor());
        // an engine on a document: unsigned means the draft is refused too
        f.t.cfg.values.put(FiGst.CFG_SIGNED, false);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("not signed off"));
    }

    @Test void intraStateSalesInvoiceSplitsIntoTwoComponentsPostsPerKeyAndWritesTheRegister() {
        Fx f = new Fx();
        f.load();
        f.sign();
        Doc b = f.bill(f.t.customer);
        assertEquals(5_000L, Data.lng(b.data(), "tax"));
        assertEquals(105_000L, b.amount());
        assertEquals("INTRA", Data.str(b.data(), "taxLayout"));
        assertEquals("11", Data.str(b.data(), "placeOfSupply"));
        @SuppressWarnings("unchecked") Map<String, Object> g = (Map<String, Object>) b.data().get("gst");
        assertEquals(gstin("11"), g.get("supplierGstin"));
        assertEquals(gstin("11"), g.get("recipientGstin"));
        Map<String, Object> line = Data.lines(b.data()).get(0);
        assertEquals("H1", line.get("hsn"));
        assertEquals("GSTX", line.get("taxCode"));
        f.post(b);
        assertEquals(-2_500L, f.bal("230200"), "CompA by key K-A");
        assertEquals(-2_500L, f.bal("230100"), "CompB at the default output tax account");
        assertEquals(2, f.register().size());
        assertTrue(f.register().stream().allMatch(d -> Data.str(d.data(), "direction").equals("OUTPUT") && "ACTIVE".equals(d.status())));
        f.e.engine.transition("sd", SdDocTypes.BILLING, b.number(), "cancel", Map.of("reason", "test"), f.e.user);
        assertEquals(0L, f.bal("230200"));
        assertTrue(f.register().stream().allMatch(d -> "VOIDED".equals(d.status())), "cancelling voids the register");
    }

    @Test void interStateSupplyGetsTheIntegratedComponentOnly() {
        Fx f = new Fx();
        f.load();
        f.sign();
        Doc b = f.bill(f.unreg);
        assertEquals("INTER", Data.str(b.data(), "taxLayout"));
        assertEquals("22", Data.str(b.data(), "placeOfSupply"));
        assertEquals(5_000L, Data.lng(b.data(), "tax"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> comps = (List<Map<String, Object>>) Data.lines(b.data()).get(0).get("taxComponents");
        assertEquals(List.of("CompC"), comps.stream().map(c -> c.get("component")).toList());
    }

    @Test void whateverIsMissingOrAmbiguousIsRefusedNeverGuessed() {
        Fx f = new Fx();
        f.load();
        f.sign();
        // a typed place of supply that differs from the determination
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer, "placeOfSupply", "22"))).contains("differs from the determination"));
        // a customer without GST party data
        String stranger = f.e.partner("CUSTOMER");
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(stranger))).contains("No GST party data"));
        // a line without HSN: the item mapping is switched off
        f.e.refs.update("fi", FiGst.GST_ITEM, f.t.goods, new ReferenceService.Change(f.t.goods, false, null), f.e.user);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("no HSN/SAC"));
        f.e.refs.update("fi", FiGst.GST_ITEM, f.t.goods, new ReferenceService.Change(f.t.goods, true, null), f.e.user);
        // a rate row that ended
        f.e.refs.update("fi", FiGst.GST_HSN_TAX, "HT1", new ReferenceService.Change("HT1", false, null), f.e.user);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("no rate row"));
        f.e.refs.update("fi", FiGst.GST_HSN_TAX, "HT1", new ReferenceService.Change("HT1", true, null), f.e.user);
        // two rate rows for the same HSN
        f.ref(FiGst.GST_HSN_TAX, "HT2", ErpEnv.m("hsn", "H1", "taxCode", "GSTX", "validFrom", "2026-06-01"));
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("both map"));
        f.e.refs.update("fi", FiGst.GST_HSN_TAX, "HT2", new ReferenceService.Change("HT2", false, null), f.e.user);
        // no place-of-supply rule
        f.e.refs.update("fi", FiGst.GST_POS_RULE, "P-OUT", new ReferenceService.Change("P-OUT", false, null), f.e.user);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("No place-of-supply rule"));
        f.e.refs.update("fi", FiGst.GST_POS_RULE, "P-OUT", new ReferenceService.Change("P-OUT", true, null), f.e.user);
        // a second default-less registration for the company
        f.ref(FiGst.GST_REGISTRATION, "REG2", ErpEnv.m("companyCode", "1000", "stateCode", "22", "gstin", gstin("22"), "registrationType", "REGD", "validFrom", "2026-01-01"));
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.bill(f.t.customer))).contains("registrations"));
    }

    static void refuses(String label, Runnable r) {
        try { r.run(); } catch (PlatformException.Invalid e) { return; }
        throw new AssertionError("not refused: " + label);
    }

    @Test void referenceDataIsValidated() {
        Fx f = new Fx();
        f.load();
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.ref(FiGst.GST_REGISTRATION, "BAD", ErpEnv.m("companyCode", "1000", "stateCode", "22", "gstin", gstin("11"), "registrationType", "REGD", "validFrom", "2026-01-01")))).contains("starts with 11"));
        refuses("FIXED without a state", () -> f.ref(FiGst.GST_POS_RULE, "BAD", ErpEnv.m("priority", 1L, "direction", "OUTPUT", "placeBasis", "FIXED", "validFrom", "2026-01-01")));
        refuses("unknown credit status", () -> f.ref(FiGst.GST_ITC_RULE, "BAD", ErpEnv.m("priority", 1L, "status", "MAYBE", "reason", "x", "validFrom", "2026-01-01")));
        refuses("unknown HSN", () -> f.ref(FiGst.GST_HSN_TAX, "BAD", ErpEnv.m("hsn", "NOPE", "taxCode", "GSTX", "validFrom", "2026-01-01")));
        refuses("validity reversed", () -> f.ref(FiGst.GST_HSN_TAX, "BAD2", ErpEnv.m("hsn", "H1", "taxCode", "GSTX", "validFrom", "2026-05-01", "validTo", "2026-04-01")));
        refuses("party that is not a partner", () -> f.ref(FiGst.GST_PARTY, "BP99999999", ErpEnv.m("stateCode", "11", "registrationType", "REGD")));
    }

    @Test void roundingScopeAndUnitComeFromConfiguration() {
        Fx f = new Fx();
        f.load();
        f.sign();
        // base 3 x 333 = 999 across three lines of 333; 2.5% of 333 = 8.325
        GstApi.Request r = new GstApi.Request("1000", FiTax.OUTPUT, LocalDate.parse("2026-11-19"), f.t.customer, null, false, null, null, null, null,
                List.of(new GstApi.LineIn(1, f.t.goods, null, null, 333), new GstApi.LineIn(2, f.t.goods, null, null, 333), new GstApi.LineIn(3, f.t.goods, null, null, 333)));
        // document scope (default): CompA 999 x 2.5% = 24.975 -> 25 for the document; lines add up to it
        GstApi.Result d = f.e.gstService.determine(r);
        assertEquals(25 + 25, d.taxMinor());
        for (var comp : List.of(0, 1)) assertEquals(25L, d.lines().stream().mapToLong(l -> l.components().get(comp).taxMinor()).sum());
        // line scope: 3 x round(8.325) = 24 per component
        f.t.cfg.values.put(FiGst.CFG_ROUND_SCOPE, "LINE");
        assertEquals(48L, f.e.gstService.determine(r).taxMinor());
        // unit 10: document scope 24.975 -> 20 (nearest multiple of 10 is 20 HALF_UP of 2.4975 units = 2 units)
        f.t.cfg.values.put(FiGst.CFG_ROUND_SCOPE, "DOCUMENT");
        f.t.cfg.values.put(FiGst.CFG_ROUND_UNIT, 10L);
        assertEquals(40L, f.e.gstService.determine(r).taxMinor());
        f.t.cfg.values.put(FiGst.CFG_ROUND_SCOPE, "SIDEWAYS");
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.e.gstService.determine(r))).contains(FiGst.CFG_ROUND_SCOPE));
    }

    @Test void vendorInvoiceFromARegisteredVendorTakesEligibleCreditAndRegistersIt() {
        Fx f = new Fx();
        f.load();
        f.sign();
        // vendor in state 22, we are in 11: place of supply 11 (recipient), vendor state 22 -> INTER: CompC 5% of 400,000 = 20,000
        Doc iv = f.ivDraft(f.t.vendor, "V-1", 420_000L);
        Doc low = f.ivDraft(f.t.vendor, "V-2", 400_000L);
        assertEquals(20_000L, Data.lng(Data.lines(iv.data()).get(0), "taxAmount"));
        String m3 = msg(assertThrows(PlatformException.Invalid.class, () -> f.e.act("mm", MmDocTypes.IV, low.number(), "post", f.e.user)));
        assertTrue(m3.contains("does not equal"), m3);
        assertEquals("POSTED", f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user).status());
        assertEquals(20_000L, f.bal("170100"), "K-C input tax account");
        assertEquals(1, f.register().size());
        assertEquals("ELIGIBLE", Data.str(f.register().get(0).data(), "itcStatus"));
    }

    @Test void creditRulesDecideEligibleIneligibleOrBlockedAndMissingRulesRefuse() {
        Fx f = new Fx();
        f.load();
        f.sign();
        f.ref(FiGst.GST_ITC_RULE, "ITC0", ErpEnv.m("priority", 1L, "status", "BLOCKED", "reason", "test: blocked category", "hsnPrefix", "H", "validFrom", "2026-01-01"));
        Doc iv = f.ivDraft(f.t.vendor, "V-1", 420_000L);
        f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user);
        assertEquals(0L, f.bal("170100"), "blocked tax is not input tax");
        assertEquals(20_000L, f.bal("550400"), "it went to the account of the blocked key");
        assertEquals("BLOCKED", Data.str(f.register().get(0).data(), "itcStatus"));
        // without any rule and without a default the invoice is refused
        f.e.refs.update("fi", FiGst.GST_ITC_RULE, "ITC0", new ReferenceService.Change("ITC0", false, null), f.e.user);
        f.e.refs.update("fi", FiGst.GST_ITC_RULE, "ITC1", new ReferenceService.Change("ITC1", false, null), f.e.user);
        assertTrue(msg(assertThrows(PlatformException.Invalid.class, () -> f.ivDraft(f.t.vendor, "V-3", 420_000L))).contains("no input tax credit rule"));
        f.t.cfg.values.put(FiGst.CFG_ITC_DEFAULT, "INELIGIBLE");
        Doc d = f.ivDraft(f.t.vendor, "V-4", 420_000L);
        assertEquals("INELIGIBLE", Data.str(Data.lines(d.data()).get(0), "itcStatus"));
    }

    @Test void reverseChargeVendorInvoicePaysTheVendorTheNetAndBooksTheLiability() {
        Fx f = new Fx();
        f.load();
        f.sign();
        // the unregistered vendor matches the reverse-charge rule; its state 22 against ours 11 is INTER, 5% = 20,000; the invoice total is the net
        f.e.refs.update("fi", FiGst.GST_PARTY, f.t.vendor, new ReferenceService.Change(f.t.vendor, true, ErpEnv.m("stateCode", "22", "registrationType", "UNREG")), f.e.user);
        Doc iv = f.ivDraft(f.t.vendor, "R-1", 400_000L);
        @SuppressWarnings("unchecked") Map<String, Object> g = (Map<String, Object>) iv.data().get("gst");
        assertEquals(true, g.get("reverseCharge"));
        assertTrue(Data.str(g, "reverseChargeReason").contains("RCM1"));
        f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user);
        assertEquals(20_000L, f.bal("170100"), "input tax (credit) debited");
        assertEquals(-20_000L, f.bal("230200"), "reverse-charge liability credited");
        assertEquals("true", String.valueOf(f.register().get(0).data().get("reverseCharge")));
        // the typed flag does it for a registered vendor too
        f.e.refs.update("fi", FiGst.GST_PARTY, f.t.vendor, new ReferenceService.Change(f.t.vendor, true, ErpEnv.m("stateCode", "22", "registrationType", "REGD")), f.e.user);
        Doc typed = f.ivDraft(f.t.vendor, "R-2", 400_000L, "reverseCharge", true);
        assertEquals(400_000L, typed.amount());
    }

    @Test void creditMemoKeepsTheScopeOfTheInvoiceAndReducesTheRegister() {
        Fx f = new Fx();
        f.load();
        f.sign();
        Doc b = f.post(f.bill(f.t.customer));
        Doc rt = f.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", b.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "test"), List.of(ErpEnv.m("billingLine", 1L, "qty", 2L)));
        f.e.act("sd", SdDocTypes.RETURN, rt.number(), "receive", f.e.user);
        Doc cm = f.e.create("sd", SdDocTypes.CREDIT_MEMO, ErpEnv.m("companyCode", "1000", "returnDoc", rt.number(), "docDate", "2026-11-20"), List.of(ErpEnv.m("billingLine", 1L, "qty", 2L)));
        assertEquals(1_000L, Data.lng(cm.data(), "tax"), "2 x 10,000 = 20,000 base, 5% in two components");
        f.e.act("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "post", f.e.user);
        long net = f.register().stream().mapToLong(d -> Data.lng(d.data(), "tax")).sum();
        assertEquals(5_000L - 1_000L, net);
    }

    @Test void reportsShowCreditWorkingsReversalsAndTheLiabilityByPeriod() {
        Fx f = new Fx();
        f.load();
        f.sign();
        GstReportService rep = new GstReportService(f.e.p.records());
        f.post(f.bill(f.t.customer));                                                   // output tax 5,000 (two components)
        Doc iv1 = f.ivDraft(f.t.vendor, "V-1", 420_000L);
        f.e.act("mm", MmDocTypes.IV, iv1.number(), "post", f.e.user);                   // eligible credit 20,000 (CompC)
        LocalDate from = LocalDate.parse("2026-11-01"), to = LocalDate.parse("2026-11-30");
        var itc = rep.itc("1000", from, to);
        assertEquals(20_000L, itc.netEligible());
        assertEquals(20_000L, itc.netByStatus().get(FiGst.ELIGIBLE));
        var liab = rep.liability("1000", from, to);
        assertEquals(5_000L, liab.outputTax());
        assertEquals(20_000L, liab.creditEligible());
        assertEquals(5_000L - 20_000L, liab.netPayable());
        assertEquals("2026-11", liab.rows().get(0).period());
        // cancelling the vendor invoice reverses the credit in the same period
        f.e.engine.transition("mm", MmDocTypes.IV, iv1.number(), "cancel", Map.of("reason", "test"), f.e.user);
        var after = rep.itc("1000", from, to);
        assertEquals(0L, after.netEligible());
        assertEquals(20_000L, after.rows().get(0).reversed());
        assertTrue(rep.itcCsv(after).contains("REVERSAL") && rep.liabilityCsv(rep.liability("1000", from, to)).contains("TOTAL"));
        assertThrows(PlatformException.Invalid.class, () -> rep.itc("1000", to, from));
    }

    @Test void statusAndFindingsDescribeWhatIsLoaded() {
        Fx f = new Fx();
        GstStatusService st = new GstStatusService(f.e.p.records(), f.e.gstService, f.e.taxService);
        Map<String, Object> s = st.status("1000");
        assertEquals(false, s.get("enabled"));
        assertEquals(false, s.get("rulesSigned"));
        f.load();
        f.t.cfg.values.put(FiGst.CFG_ENABLED, true);
        assertTrue(st.findings("1000").stream().anyMatch(x -> x.severity().equals("ERROR") && x.message().contains("not signed")));
        f.sign();
        assertTrue(st.findings("1000").stream().noneMatch(x -> x.severity().equals("ERROR")));
        assertNotNull(st.status("1000").get("loaded"));
    }
}
