package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** PostingApi through a fake caller module: determination, idempotency, failure without trace, reversal ownership, document flow. */
class PostingApiTest {
    private static final String C = "1000";
    private final FiEnv env = new FiEnv().company(C, "INR", null, 2026);
    private final PostingApi api = env.posting;

    /** A stand-in for the MM module: keeps its own documents and posts through the published API only. */
    static class FakeMm {
        record Gr(String id, String poId, long value, String fiDocument) {}
        final List<Gr> docs = new ArrayList<>();
        private final PostingApi fi;
        FakeMm(PostingApi fi) { this.fi = fi; }

        Gr receive(String id, String poId, long value, String materialGroup) {
            PostingResult r = fi.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", id, null,
                    null, null, Map.of("materialGroup", materialGroup), List.of(new PostingRequest.Item("VALUE", value)),
                    List.of(new DocumentRef("MM_PO", poId)), "mm.user"));
            Gr g = new Gr(id, poId, value, r.documentNumber());
            docs.add(g);
            return g;
        }
    }

    private PostingRequest sales(String id, String partner, long net, long tax) {
        List<PostingRequest.Item> items = tax > 0
                ? List.of(new PostingRequest.Item("GROSS", net + tax), new PostingRequest.Item("NET", net), new PostingRequest.Item("TAX", tax))
                : List.of(new PostingRequest.Item("GROSS", net), new PostingRequest.Item("NET", net));
        return new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-12"), "INR", "sd", "SD_BILLING", id, partner,
                null, null, Map.of(), items, List.of(), "sd.user");
    }

    @Test void postsGoodsReceiptWithAccountsFromRulesAndLinksTheDocumentFlow() {
        FakeMm mm = new FakeMm(api);
        FakeMm.Gr g = mm.receive("5000001", "4500001", 250_000, "RM");
        assertEquals("JV/26-27/000001", g.fiDocument());
        var e = env.store.findEntry(C, g.fiDocument()).orElseThrow();
        assertEquals("140100", e.lines().get(0).account());   // RM -> the generic inventory rule
        assertEquals(250_000, e.lines().get(0).debit());
        assertEquals("230600", e.lines().get(1).account());
        assertEquals(250_000, e.lines().get(1).credit());
        assertEquals("mm.user", e.postedBy());
        var flow = env.links.flow(new DocumentRef("MM_PO", "4500001"), 50);
        assertTrue(flow.stream().anyMatch(l -> l.target().equals(new DocumentRef("FI_DOC", C + ":" + g.fiDocument()))), String.valueOf(flow));
        assertTrue(flow.stream().anyMatch(l -> l.source().equals(new DocumentRef("MM_GR", "5000001"))));
    }

    @Test void moreSpecificRuleWinsAndRulesCanBeChangedWithoutCode() {
        FakeMm mm = new FakeMm(api);
        var fg = env.store.findEntry(C, mm.receive("5000002", "4500002", 100, "FG").fiDocument()).orElseThrow();
        assertEquals("140200", fg.lines().get(0).account());      // material group FG has its own rule
        env.determination.createRule(new DeterminationService.RuleRequest("GR_FOR_PO", "INVENTORY", C, "*", "*", "*", "*", "140100", "company override"), "admin");
        var again = env.store.findEntry(C, mm.receive("5000003", "4500003", 100, "FG").fiDocument()).orElseThrow();
        assertEquals("140100", again.lines().get(0).account(), "company-specific beats material-group-specific");
    }

    @Test void salesBillingPostsReceivablesWithPartnerAndOptionalTaxLine() {
        String cust = env.partner("CUSTOMER");
        PostingResult noTax = api.post(sales("B1", cust, 100_000, 0));
        assertEquals(2, noTax.lines().size());
        PostingResult withTax = api.post(sales("B2", cust, 100_000, 18_000));
        assertEquals(3, withTax.lines().size());
        assertEquals(118_000, withTax.lines().stream().mapToLong(PostingResult.Line::debit).sum());
        assertEquals(cust, withTax.lines().get(0).partnerId());
        // the receivable is an open item of the customer
        assertEquals(2, env.subledger.openItems(C, "AR", cust, true).size());
        assertTrue(env.reports.trialBalance(C, com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).balanced());
    }

    @Test void aDocumentIsPostedOnlyOncePerEvent() {
        FakeMm mm = new FakeMm(api);
        mm.receive("5000010", "4500010", 500, "RM");
        PlatformException.Conflict c = assertThrows(PlatformException.Conflict.class, () -> mm.receive("5000010", "4500010", 500, "RM"));
        assertTrue(c.getMessage().contains("already posted"), c.getMessage());
        assertEquals(1, env.store.entries(C).size());
        assertEquals(1, mm.docs.size());
    }

    @Test void failedDeterminationLeavesNoTraceInFinance() {
        // switch the only INVENTORY rule off: determination cannot find an account
        long rule = env.detStore.rules("GR_FOR_PO").stream().filter(r -> r.accountKey().equals("INVENTORY") && r.materialGroup().equals("*")).findFirst().orElseThrow().id();
        env.determination.updateRule(rule, null, null, false, "admin");
        FakeMm mm = new FakeMm(api);
        LedgerException ex = assertThrows(LedgerException.class, () -> mm.receive("5000020", "4500020", 500, "RM"));
        assertTrue(ex.getMessage().contains("INVENTORY"), ex.getMessage());
        assertEquals(0, env.store.entries(C).size());
        assertTrue(env.detStore.postingRef(C, "mm", "MM_GR", "5000020", "GR_FOR_PO").isEmpty());
        assertTrue(env.linkStore.all().isEmpty());
        // nothing was consumed either: the next good posting gets number 1 and sequence 1
        env.determination.updateRule(rule, null, null, true, "admin");
        PostingResult ok = api.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "5000021", null,
                null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 5)), List.of(), "mm.user"));
        assertEquals("JV/26-27/000001", ok.documentNumber());
        assertEquals(1, ok.sequence());
    }

    @Test void closedPeriodAndUnknownCompanyAreRejectedBeforeAnyWrite() {
        env.ledger.setPeriodStatus(C, "2026-06", com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus.CLOSED, "u");
        FakeMm mm = new FakeMm(api);
        assertThrows(LedgerException.class, () -> mm.receive("5000030", "4500030", 5, "RM"));
        assertEquals(0, env.store.entries(C).size());
        PostingRequest bad = new PostingRequest(BusinessEvents.GR_FOR_PO, "9999", LocalDate.parse("2026-07-10"), "INR", "mm", "MM_GR", "x", null,
                null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 5)), List.of(), "u");
        assertTrue(assertThrows(LedgerException.class, () -> api.post(bad)).getMessage().contains("not set up"));
    }

    @Test void requestValidationReportsEveryProblem() {
        PostingRequest bad = new PostingRequest("NOPE", C, null, "", "MM", "gr", "", null, null, null, Map.of("colour", "red"), List.of(), null, "u");
        LedgerException ex = assertThrows(LedgerException.class, () -> api.post(bad));
        String m = ex.getMessage();
        assertTrue(m.contains("Source module"), m);
        assertTrue(m.contains("Source document type"), m);
        assertTrue(m.contains("Source document id"), m);
        LedgerException ex2 = assertThrows(LedgerException.class, () -> api.post(new PostingRequest("NOPE", C, null, "", "mm", "MM_GR", "1", null, null, null,
                Map.of("colour", "red"), List.of(), null, "u")));
        String m2 = ex2.getMessage();
        assertTrue(m2.contains("does not exist"), m2);
        assertTrue(m2.contains("Posting date"), m2);
        assertTrue(m2.contains("Currency"), m2);
        assertTrue(m2.contains("amount item"), m2);
        assertTrue(m2.contains("Unknown dimension"), m2);
        // component / amount / partner rules
        LedgerException ex3 = assertThrows(LedgerException.class, () -> api.post(sales("B9", null, 100, 0)));
        assertTrue(ex3.getMessage().contains("business partner is required"), ex3.getMessage());
        String cust = env.partner("CUSTOMER");
        PostingRequest neg = new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-12"), "INR", "sd", "SD_BILLING", "B10", cust, null, null,
                Map.of(), List.of(new PostingRequest.Item("GROSS", 100), new PostingRequest.Item("NET", -100), new PostingRequest.Item("BOGUS", 1)), List.of(), "u");
        String m3 = assertThrows(LedgerException.class, () -> api.post(neg)).getMessage();
        assertTrue(m3.contains("must be positive"), m3);
        assertTrue(m3.contains("Unknown amount component BOGUS"), m3);
        // a vendor cannot be billed as a customer
        String vendor = env.partner("VENDOR");
        assertThrows(LedgerException.class, () -> api.post(sales("B11", vendor, 100, 0)));
        // the internal revaluation event is not open to modules
        PostingRequest fx = new PostingRequest("FX_REVALUATION", C, LocalDate.parse("2026-06-12"), "INR", "mm", "MM_X", "1", null, null, null, Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", 1)), List.of(), "u");
        assertTrue(assertThrows(LedgerException.class, () -> api.post(fx)).getMessage().contains("internal"));
        assertEquals(0, env.store.entries(C).size());
    }

    @Test void unbalancedTemplatesAreImpossibleAsTheSameComponentIsUsedOnBothSides() {
        // GR_FOR_PO uses VALUE on both lines, so one amount always posts a balanced document
        FakeMm mm = new FakeMm(api);
        var e = env.store.findEntry(C, mm.receive("5000040", "4500040", 123_457, "RM").fiDocument()).orElseThrow();
        assertEquals(e.totalDebit(), e.totalCredit());
        // an invoice whose NET + TAX does not equal GROSS is refused by the ledger's balance rule, not posted
        String vendor = env.partner("VENDOR");
        PostingRequest inv = new PostingRequest(BusinessEvents.INVOICE_RECEIPT, C, LocalDate.parse("2026-06-12"), "INR", "mm", "MM_INV", "I1", vendor, null, null,
                Map.of(), List.of(new PostingRequest.Item("NET", 1000), new PostingRequest.Item("TAX", 180), new PostingRequest.Item("GROSS", 1170)), List.of(), "u");
        assertTrue(assertThrows(LedgerException.class, () -> api.post(inv)).getMessage().toLowerCase().contains("balance"));
        assertEquals(1, env.store.entries(C).size());
    }

    @Test void foreignCurrencyDocumentsAreConvertedAtTheMasterDataRate() {
        String vendor = env.partner("VENDOR");
        PostingRequest inv = new PostingRequest(BusinessEvents.INVOICE_RECEIPT, C, LocalDate.parse("2026-06-12"), "USD", "mm", "MM_INV", "I2", vendor, null, null,
                Map.of(), List.of(new PostingRequest.Item("NET", 100_00), new PostingRequest.Item("GROSS", 100_00)), List.of(), "u");
        LedgerException noRate = assertThrows(LedgerException.class, () -> api.post(inv));
        assertTrue(noRate.getMessage().contains("No exchange rate USD to INR"), noRate.getMessage());
        env.rate("USD", "INR", "2026-06-01", "83.25");
        PostingResult r = api.post(inv);
        assertEquals(8_325_00, r.lines().get(0).debit());
        assertEquals(100_00, r.lines().get(0).txnDebit());
        assertEquals("USD", r.lines().get(0).currency());
        assertEquals(8_325_00, r.lines().get(1).credit());
    }

    @Test void simulateChecksEverythingButWritesNothing() {
        PostingPreview ok = api.simulate(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "S1", null,
                null, null, Map.of("materialGroup", "FG"), List.of(new PostingRequest.Item("VALUE", 777)), List.of(), "u"));
        assertTrue(ok.ok(), String.valueOf(ok.errors()));
        assertEquals("140200", ok.lines().get(0).account());
        assertNotNull(ok.lines().get(0).ruleId());
        PostingPreview closed = api.simulate(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2031-06-10"), "INR", "mm", "MM_GR", "S2", null,
                null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 777)), List.of(), "u"));
        assertFalse(closed.ok());
        assertTrue(closed.errors().get(0).contains("No fiscal period"), String.valueOf(closed.errors()));
        assertEquals(0, env.store.entries(C).size());
        assertTrue(env.detStore.postingRef(C, "mm", "MM_GR", "S1", "GR_FOR_PO").isEmpty());
    }

    @Test void onlyTheOwningModuleMayReverseAndTheReversalIsLinked() {
        FakeMm mm = new FakeMm(api);
        String doc = mm.receive("5000050", "4500050", 900, "RM").fiDocument();
        assertTrue(assertThrows(LedgerException.class, () -> api.reverse(new ReversalRequest(C, doc, null, "oops", "sd", "u"))).getMessage().contains("may not reverse"));
        PostingResult rev = api.reverse(new ReversalRequest(C, doc, null, "wrong receipt", "mm", "mm.user"));
        assertTrue(rev.documentNumber().startsWith("RV/"));
        assertTrue(env.links.flow(new DocumentRef("FI_DOC", C + ":" + doc), 20).stream()
                .anyMatch(l -> l.kind().name().equals("REVERSAL") && l.target().id().equals(C + ":" + rev.documentNumber())));
        assertTrue(assertThrows(LedgerException.class, () -> api.reverse(new ReversalRequest(C, doc, null, "again", "mm", "u"))).getMessage().contains("already reversed"));
        // a manual journal was not posted through the API at all
        var manual = env.ledger.post(new com.alphaxine.alphavyne.fi.internal.domain.Draft(C, LocalDate.parse("2026-06-10"),
                com.alphaxine.alphavyne.fi.internal.domain.EntryType.STANDARD, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.ALL, "m", "",
                List.of(new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("160200", 5L, 0L, ""), new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("310100", 0L, 5L, "")), null), "u");
        assertTrue(assertThrows(LedgerException.class, () -> api.reverse(new ReversalRequest(C, manual.number(), null, "x", "mm", "u"))).getMessage().contains("not posted through PostingApi"));
    }

    @Test void postAndReverseDemandTheCallersTransaction() throws Exception {
        for (String name : new String[] {"post", "reverse"}) {
            Method m = com.alphaxine.alphavyne.fi.internal.service.PostingService.class.getMethod(name, name.equals("post") ? PostingRequest.class : ReversalRequest.class);
            Transactional t = m.getAnnotation(Transactional.class);
            assertNotNull(t);
            assertEquals(Propagation.MANDATORY, t.propagation(), name);
        }
    }

    @Test void twoCompaniesPostIndependentlyWithTheirOwnRules() {
        env.company("2000", "INR", null, 2026);
        env.determination.createRule(new DeterminationService.RuleRequest("GR_FOR_PO", "INVENTORY", "2000", "*", "*", "*", "*", "140200", "company 2000"), "admin");
        FakeMm mm = new FakeMm(api);
        String d1 = mm.receive("6000001", "P1", 10, "RM").fiDocument();
        PostingResult second = api.post(new PostingRequest(BusinessEvents.GR_FOR_PO, "2000", LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "6000002", null,
                null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 10)), List.of(), "u"));
        assertEquals("JV/26-27/000001", d1);
        assertEquals("JV/26-27/000001", second.documentNumber(), "every company numbers on its own");
        assertEquals("140200", second.lines().get(0).account());
        assertEquals("140100", env.store.findEntry(C, d1).orElseThrow().lines().get(0).account());
    }
}
