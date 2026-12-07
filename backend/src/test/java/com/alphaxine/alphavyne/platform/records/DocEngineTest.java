package com.alphaxine.alphavyne.platform.records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DocEngineTest {
    static final Principal MAKER = KitEnv.user("maker", "tst.order.read", "tst.order.create", "tst.order.release", "tst.order.close", "tst.order.cancel", "tst.order.update", "workflow.inbox.read");
    static final Principal L1 = KitEnv.user("approver1", "tst.order.read", "workflow.inbox.read", "workflow.approval.level1");
    static final Principal L2 = KitEnv.user("approver2", "tst.order.read", "workflow.inbox.read", "workflow.approval.level2");

    Doc order(KitEnv k, long price) { return k.engine.create("tst", "ORDER", k.header(), k.lines(price), MAKER); }

    void chain(KitEnv k, String company, Long min, Long max, String... perms) {
        List<WorkflowService.StepIn> steps = new java.util.ArrayList<>();
        for (String p : perms) steps.add(new WorkflowService.StepIn(null, p, null));
        k.workflow.createChain(new WorkflowService.ChainIn("tst.ORDER", company, "INR", min, max, steps, "test", true), "admin");
    }

    @Test void createValidatesEveryFieldAndReportsAllProblems() {
        KitEnv k = new KitEnv();
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "9999"); h.put("docDate", "not-a-date"); h.put("currency", "XXX"); h.put("vendor", "BP99999999"); h.put("bogus", 1L); h.put("priority", "MEDIUM"); h.put("category", "NOPE");
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", h, List.of(Map.of("material", "NOPE", "qty", -1L, "price", 5L)), MAKER));
        String all = String.join("|", e.errors());
        for (String part : new String[] {"company code 9999", "Date is not a valid date", "currency XXX", "business partner BP99999999", "Unknown field 'bogus'", "Priority must be one of", "not an active CATEGORY", "material NOPE", "Quantity must not be negative"}) {
            assertTrue(all.contains(part), "missing: " + part + " in " + all);
        }
        assertTrue(k.records.of("tst").list(RecordStore.Query.of("ORDER")).isEmpty(), "nothing is stored when validation fails");
    }

    @Test void moneyMustBeWholeMinorUnitsAndQuantitiesHaveAtMostThreeDecimals() {
        KitEnv k = new KitEnv();
        Map<String, Object> l = new LinkedHashMap<>(k.lines(100).get(0));
        l.put("price", 10.5);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", k.header(), List.of(l), MAKER)).getMessage().contains("Price is not a valid"));
        l.put("price", 10L); l.put("qty", new java.math.BigDecimal("1.2345"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", k.header(), List.of(l), MAKER)).getMessage().contains("at most 3 decimals"));
        l.put("qty", "2.500");
        Doc d = k.engine.create("tst", "ORDER", k.header(), List.of(l), MAKER);
        assertEquals(10L, d.amount());
        assertEquals(new java.math.BigDecimal("2.5"), com.alphaxine.alphavyne.platform.common.records.Data.dec(com.alphaxine.alphavyne.platform.common.records.Data.lines(d.data()).get(0), "qty"));
    }

    @Test void createNumbersTheDocumentDerivesHeaderColumnsAuditsAndPublishesAnEvent() {
        KitEnv k = new KitEnv();
        Doc d = order(k, 12_500);
        assertEquals("TO-0000001", d.number());
        assertEquals("DRAFT", d.status());
        assertEquals(12_500L, d.amount());
        assertEquals(k.vendor, d.partnerId());
        assertEquals("1000", d.companyCode());
        assertEquals("INR", d.currency());
        assertEquals(1L, com.alphaxine.alphavyne.platform.common.records.Data.lines(d.data()).get(0).get("lineNo"));
        assertEquals("TO-0000002", order(k, 1).number());
        assertTrue(k.audit.events.stream().anyMatch(a -> a.action().equals("ORDER_CREATED") && a.objectId().equals("TO-0000001")));
        assertEquals(2, k.outbox.list("PENDING", 10).size());
        assertEquals("tst.order.created", k.outbox.list("PENDING", 10).get(1).data().get("topic"));
    }

    @Test void permissionsAndOrgScopeAreEnforced() {
        KitEnv k = new KitEnv();
        Principal reader = KitEnv.user("reader", "tst.order.read");
        assertThrows(PlatformException.Forbidden.class, () -> k.engine.create("tst", "ORDER", k.header(), k.lines(5), reader));
        Doc d = order(k, 5);
        assertEquals(d.number(), k.engine.get("tst", "ORDER", d.number(), reader).number());
        Principal other = KitEnv.userScoped("other", java.util.Set.of("2000"), "tst.order.read", "tst.order.create");
        assertThrows(PlatformException.Forbidden.class, () -> k.engine.get("tst", "ORDER", d.number(), other));
        assertThrows(PlatformException.Forbidden.class, () -> k.engine.create("tst", "ORDER", k.header(), k.lines(5), other));
        assertTrue(k.engine.list("tst", "ORDER", RecordStore.Query.of("ORDER"), other).isEmpty(), "documents of other company codes are left out of lists");
        assertThrows(PlatformException.Forbidden.class, () -> k.engine.get("tst", "ORDER", d.number(), KitEnv.user("nobody")));
    }

    @Test void editingIsOnlyAllowedInEditableStatusesAndDetectsStaleVersions() {
        KitEnv k = new KitEnv();
        Doc d = order(k, 5);
        Map<String, Object> h = k.header(); h.put("note", "changed");
        Doc u = k.engine.update("tst", "ORDER", d.number(), h, k.lines(7), d.version(), MAKER);
        assertEquals(7L, u.amount());
        assertEquals("changed", u.data().get("note"));
        assertThrows(PlatformException.Conflict.class, () -> k.engine.update("tst", "ORDER", d.number(), h, k.lines(8), d.version(), MAKER));
        k.engine.transition("tst", "ORDER", d.number(), "cancel", Map.of(), MAKER);
        assertThrows(PlatformException.Conflict.class, () -> k.engine.update("tst", "ORDER", d.number(), h, k.lines(9), null, MAKER));
    }

    @Test void transitionsFollowTheStatusModelAndRunTheHook() {
        KitEnv k = new KitEnv();
        Doc d = order(k, 5);
        assertThrows(PlatformException.Conflict.class, () -> k.engine.transition("tst", "ORDER", d.number(), "close", Map.of("reason", "x"), MAKER));   // not RELEASED yet
        Doc r = k.engine.transition("tst", "ORDER", d.number(), "release", Map.of(), MAKER);           // no chain: immediate
        assertEquals("RELEASED", r.status());
        assertEquals("release", r.data().get("lastAction"));
        assertEquals(List.of("release:" + d.number()), k.hookLog);
        assertThrows(PlatformException.Invalid.class, () -> k.engine.transition("tst", "ORDER", d.number(), "close", Map.of(), MAKER));          // required parameter
        assertThrows(PlatformException.Invalid.class, () -> k.engine.transition("tst", "ORDER", d.number(), "close", Map.of("reason", "veto"), MAKER));   // hook veto
        assertEquals("RELEASED", k.engine.get("tst", "ORDER", d.number(), MAKER).status());
        assertEquals("CLOSED", k.engine.transition("tst", "ORDER", d.number(), "close", Map.of("reason", "done"), MAKER).status());
        assertThrows(PlatformException.Forbidden.class, () -> k.engine.transition("tst", "ORDER", order(k, 1).number(), "release", Map.of(), KitEnv.user("x", "tst.order.read")));
        assertThrows(PlatformException.NotFound.class, () -> k.engine.transition("tst", "ORDER", d.number(), "explode", Map.of(), MAKER));
    }

    @Test void approvalChainHoldsTheDocumentUntilEveryLevelApprovedAndMakerCannotApprove() {
        KitEnv k = new KitEnv();
        chain(k, "*", 0L, null, "workflow.approval.level1", "workflow.approval.level2");
        Doc d = order(k, 50_000);
        Doc w = k.engine.transition("tst", "ORDER", d.number(), "release", Map.of(), MAKER);
        assertEquals("IN_APPROVAL", w.status());
        assertTrue(k.hookLog.isEmpty(), "the action has not run yet");
        assertThrows(PlatformException.Conflict.class, () -> k.engine.update("tst", "ORDER", d.number(), k.header(), k.lines(1), null, MAKER));
        ApprovalApi.Request req = k.workflow.latest("tst.ORDER", d.number()).orElseThrow();
        assertEquals(2, req.steps().size());
        // inbox: only level-1 holders see it, and never the maker
        assertEquals(1, k.decisions.inbox(L1).size());
        assertEquals(0, k.decisions.inbox(L2).size());
        Principal makerWithL1 = KitEnv.user("maker", "workflow.inbox.read", "workflow.approval.level1");
        assertEquals(0, k.decisions.inbox(makerWithL1).size());
        assertThrows(PlatformException.Forbidden.class, () -> k.decisions.decide(req.id(), true, "", makerWithL1));
        assertThrows(PlatformException.Forbidden.class, () -> k.decisions.decide(req.id(), true, "", L2));   // wrong level
        k.decisions.decide(req.id(), true, "ok", L1);
        assertEquals("IN_APPROVAL", k.engine.get("tst", "ORDER", d.number(), MAKER).status());
        // the level-1 approver may not also approve level 2
        Principal l1AndL2 = KitEnv.user("approver1", "workflow.inbox.read", "workflow.approval.level1", "workflow.approval.level2");
        assertTrue(assertThrows(PlatformException.Forbidden.class, () -> k.decisions.decide(req.id(), true, "", l1AndL2)).getMessage().contains("Segregation of duties"));
        k.decisions.decide(req.id(), true, "ok", L2);
        Doc done = k.engine.get("tst", "ORDER", d.number(), MAKER);
        assertEquals("RELEASED", done.status());
        assertFalse(done.data().containsKey("approval"));
        assertEquals(List.of("release:" + d.number()), k.hookLog);
        assertEquals("APPROVED", k.workflow.latest("tst.ORDER", d.number()).orElseThrow().status());
        assertThrows(PlatformException.Conflict.class, () -> k.decisions.decide(req.id(), true, "", L2));
    }

    @Test void rejectionNeedsACommentAndReturnsTheDocumentToItsPreviousStatus() {
        KitEnv k = new KitEnv();
        chain(k, "*", 0L, null, "workflow.approval.level1");
        Doc d = order(k, 10);
        k.engine.transition("tst", "ORDER", d.number(), "release", Map.of(), MAKER);
        ApprovalApi.Request req = k.workflow.latest("tst.ORDER", d.number()).orElseThrow();
        assertThrows(PlatformException.Invalid.class, () -> k.decisions.decide(req.id(), false, " ", L1));
        k.decisions.decide(req.id(), false, "too expensive", L1);
        Doc back = k.engine.get("tst", "ORDER", d.number(), MAKER);
        assertEquals("DRAFT", back.status());
        assertEquals("too expensive", ((Map<?, ?>) back.data().get("lastRejection")).get("comment"));
        assertTrue(k.hookLog.isEmpty());
        // it can be released again and a new request opens
        assertEquals("IN_APPROVAL", k.engine.transition("tst", "ORDER", d.number(), "release", Map.of(), MAKER).status());
    }

    @Test void chainSelectionUsesAmountRangeAndPrefersTheCompanySpecificChain() {
        KitEnv k = new KitEnv();
        chain(k, "*", 0L, 99_999L, "workflow.approval.level1");
        chain(k, "*", 100_000L, null, "workflow.approval.level1", "workflow.approval.level2");
        chain(k, "1000", 0L, 99_999L, "workflow.approval.level3");
        assertEquals(1, k.workflow.submit("tst.ORDER", "A", "2000", 50_000, "INR", "m", "t", Map.of()).orElseThrow().steps().size());
        assertEquals("workflow.approval.level3", k.workflow.submit("tst.ORDER", "B", "1000", 50_000, "INR", "m", "t", Map.of()).orElseThrow().steps().get(0).permission());
        assertEquals(2, k.workflow.submit("tst.ORDER", "C", "2000", 100_000, "INR", "m", "t", Map.of()).orElseThrow().steps().size());
        assertTrue(k.workflow.submit("tst.ORDER", "D", "2000", 50_000, "USD", "m", "t", Map.of()).isEmpty(), "no chain for another currency: proceeds without approval");
        assertThrows(PlatformException.Conflict.class, () -> k.workflow.submit("tst.ORDER", "A", "2000", 50_000, "INR", "m", "t", Map.of()));   // already pending
    }

    @Test void chainConfigurationIsValidatedAndOverlapsAreRejected() {
        KitEnv k = new KitEnv();
        chain(k, "*", 0L, 1000L, "workflow.approval.level1");
        PlatformException.Invalid overlap = assertThrows(PlatformException.Invalid.class, () -> chain(k, "*", 500L, 2000L, "workflow.approval.level1"));
        assertTrue(overlap.getMessage().contains("overlaps"));
        assertThrows(PlatformException.Invalid.class, () -> chain(k, "*", 5000L, null, "no.such.permission"));
        assertThrows(PlatformException.Invalid.class, () -> k.workflow.createChain(new WorkflowService.ChainIn("BAD", "*", "INR", 0L, null, List.of(), null, true), "a"));
        Doc c = k.workflow.chains().get(0);
        k.workflow.updateChain(c.number(), new WorkflowService.ChainIn("tst.ORDER", "*", "INR", 0L, 1000L, List.of(new WorkflowService.StepIn(1, "workflow.approval.level1", "x")), "", false), "admin");
        chain(k, "*", 500L, 2000L, "workflow.approval.level1");   // fine now: the first chain is switched off
        assertTrue(k.audit.events.stream().anyMatch(a -> a.action().equals("CHAIN_UPDATED")));
    }

    @Test void referenceDataIsConfigurationWithItsOwnPermissionsAndFeedsRefFields() {
        KitEnv k = new KitEnv();
        Principal cfg = KitEnv.user("cfg", "tst.config.read", "tst.config.update");
        assertThrows(PlatformException.Forbidden.class, () -> k.refs.create("tst", "CATEGORY", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("A", true, Map.of("name", "A")), KitEnv.user("x", "tst.config.read")));
        k.refs.create("tst", "CATEGORY", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("a1", true, Map.of("name", "Alpha")), cfg);
        assertEquals("A1", k.refs.list("tst", "CATEGORY", cfg).get(0).number());
        assertThrows(PlatformException.Conflict.class, () -> k.refs.create("tst", "CATEGORY", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("A1", true, Map.of("name", "Dup")), cfg));
        assertThrows(PlatformException.Invalid.class, () -> k.refs.create("tst", "CATEGORY", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("B 2", true, Map.of()), cfg));
        Map<String, Object> h = k.header(); h.put("category", "A1");
        assertEquals("A1", k.engine.create("tst", "ORDER", h, k.lines(1), MAKER).data().get("category"));
        k.refs.update("tst", "CATEGORY", "A1", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(null, false, null), cfg);
        assertThrows(PlatformException.Invalid.class, () -> k.engine.create("tst", "ORDER", h, k.lines(1), MAKER));   // switched off: no longer selectable
        assertTrue(k.audit.events.stream().anyMatch(a -> a.action().equals("REFERENCE_UPDATED")));
    }

    @Test void documentFlowLinksAreRecordedThroughTheEngine() {
        KitEnv k = new KitEnv();
        Doc d = order(k, 5);
        k.engine.follow(d, "FI_DOC", "1000:JV1", "1000", "maker");
        var flow = k.links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("TST_ORDER", d.number()), 10);
        assertEquals(1, flow.size());
        assertEquals("FI_DOC", flow.get(0).target().type());
    }
}
