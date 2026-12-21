package com.alphaxine.alphavyne.gapa1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.iam.api.PrincipalLookup;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.workflow.api.ApproverRelation;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.DelegationService;
import com.alphaxine.alphavyne.platform.workflow.internal.EscalationService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowConfigKeys;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** PLATFORM-046 (approver by relation), 024/050 (delegation), 049 (reminder and escalation): all flags default off with unchanged behaviour. Same scenario on PostgreSQL (PostgresGapA1Test). */
public class WorkflowFoundationsTest {
    static Principal who(String name, String... perms) { return new Principal("u-" + name, name, name, Set.of(perms), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"))); }

    static List<Map<String, Object>> events(ErpEnv e, String topic) {
        return e.outboxService.list(null, 500).stream().filter(d -> topic.equals(Data.str(d.data(), "topic"))).map(d -> { @SuppressWarnings("unchecked") Map<String, Object> p = (Map<String, Object>) d.data().get("payload"); return p; }).toList();
    }

    public static void scenario(ErpEnv e, Consumer<Duration> advance) {
        var cfg = e.p.config();
        for (var k : new WorkflowConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        Principal anna = who("anna", WorkflowPermissions.INBOX_READ), boss = who("boss", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL1, WorkflowPermissions.LEVEL2),
                carol = who("carol", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL1), deputy = who("deputy", WorkflowPermissions.INBOX_READ), esc = who("esc", WorkflowPermissions.INBOX_READ, WorkflowPermissions.ESCALATED);
        Map<String, Principal> people = new HashMap<>(Map.of("boss", boss, "carol", carol, "deputy", deputy, "esc", esc, "anna", anna));
        PrincipalLookup lookup = u -> Optional.ofNullable(people.get(u));
        ApproverRelation rel = new ApproverRelation() {
            public String relation() { return "test.boss"; }
            public String description() { return "test"; }
            public Optional<String> approver(String docType, String docId) { return docId.startsWith("X") ? Optional.empty() : Optional.of("boss"); }
        };
        var wf = e.workflow;
        wf.setCollaborators(List.of(rel), cfg, e.outboxService);
        e.p.numbering().ensureRange(WorkflowService.DELEGATION_RANGE, "*", 0, "DG-", 6, "Approval delegations");
        var dec = new com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService(wf, List.of(), e.p.audit(), e.p.clock());
        var delegations = new DelegationService(wf, e.p.numbering(), e.p.audit(), e.p.clock(), lookup);
        dec.setDelegations(delegations);
        var esca = new EscalationService(wf, e.p.audit(), e.p.clock());

        assertThrows(PlatformException.Invalid.class, () -> wf.createChain(new WorkflowService.ChainIn("hcm.NOPE", "*", "*", 0L, null, List.of(new WorkflowService.StepIn(1, WorkflowPermissions.LEVEL1, "x", "no.such")), "t", true), "admin"),
                "a step may only name a relation that a module offers");
        wf.createChain(new WorkflowService.ChainIn("hcm.LEAVEREQUEST", "*", "*", 0L, null, List.of(new WorkflowService.StepIn(1, WorkflowPermissions.LEVEL1, "Manager", "test.boss")), "t", true), "admin");
        wf.createChain(new WorkflowService.ChainIn("hcm.RESIGNATION", "*", "*", 0L, null, List.of(new WorkflowService.StepIn(1, WorkflowPermissions.LEVEL1, "Manager", "test.boss"), new WorkflowService.StepIn(2, WorkflowPermissions.LEVEL2, "HR")), "t", true), "admin");

        // 1. all flags off: the relation is ignored, the permission alone decides (identical to before)
        var r1 = wf.submit("hcm.LEAVEREQUEST", "LR-1", "1000", 0, "INR", "anna", "Leave LR-1", Map.of()).orElseThrow();
        assertFalse(wf.requests("PENDING").stream().anyMatch(d -> d.data().containsKey("approvers")), "no approver stored with the flag off");
        assertEquals("APPROVED", dec.decide(r1.id(), true, "ok", carol).status(), "carol holds the permission; no relation applies");
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(wf.submit("hcm.LEAVEREQUEST", "LR-2", "1000", 0, "INR", "anna", "Leave LR-2", Map.of()).orElseThrow().id(), true, "", deputy));
        assertEquals(0, esca.sweep("system").reminded() + esca.sweep("system").escalated(), "escalation is off");
        advance.accept(Duration.ofHours(100));
        assertEquals(new EscalationService.Result(0, 0), esca.sweep("system"), "still nothing with the flag off");
        assertTrue(events(e, "workflow.request.escalated").isEmpty());

        // 2. approver by relation
        cfg.values.put(WorkflowConfigKeys.BY_RELATION, true);
        var r3 = wf.submit("hcm.LEAVEREQUEST", "LR-3", "1000", 0, "INR", "anna", "Leave LR-3", Map.of()).orElseThrow();
        Doc d3 = wf.requests("PENDING").stream().filter(d -> d.number().equals(r3.id())).findFirst().orElseThrow();
        assertEquals("boss", ((Map<?, ?>) d3.data().get("approvers")).get("1"));
        PlatformException.Forbidden f = assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r3.id(), true, "", carol));
        assertTrue(f.getMessage().contains("assigned to boss"), f.getMessage());
        assertTrue(dec.inbox(carol).stream().noneMatch(d -> d.number().equals(r3.id())), "not in the inbox of somebody it is not assigned to");
        assertTrue(dec.inbox(boss).stream().anyMatch(d -> d.number().equals(r3.id())));
        assertThrows(PlatformException.Invalid.class, () -> wf.submit("hcm.LEAVEREQUEST", "X-1", "1000", 0, "INR", "anna", "Leave X-1", Map.of()), "no approver can be determined: refused, nothing opened");
        assertTrue(wf.latest("hcm.LEAVEREQUEST", "X-1").isEmpty());
        assertEquals("APPROVED", dec.decide(r3.id(), true, "ok", boss).status());

        // 3. delegation (flag off first: stored, ignored)
        var r4 = wf.submit("hcm.LEAVEREQUEST", "LR-4", "1000", 0, "INR", "anna", "Leave LR-4", Map.of()).orElseThrow();
        String today = LocalDate.now(e.p.clock()).toString(), from = LocalDate.now(e.p.clock()).minusDays(1).toString(), to = LocalDate.now(e.p.clock()).plusDays(2).toString();
        assertThrows(PlatformException.Forbidden.class, () -> delegations.create(new DelegationService.In("boss", "deputy", from, to, null, "leave"), deputy), "only my own approvals");
        assertThrows(PlatformException.Invalid.class, () -> delegations.create(new DelegationService.In(null, "nobody", from, to, null, ""), boss), "substitute must be an active login");
        assertThrows(PlatformException.Invalid.class, () -> delegations.create(new DelegationService.In(null, "boss", from, to, null, ""), boss), "not oneself");
        assertThrows(PlatformException.Invalid.class, () -> delegations.create(new DelegationService.In(null, "deputy", to, from, null, ""), boss), "dates in order");
        Doc dg = delegations.create(new DelegationService.In(null, "deputy", from, to, "hcm.LEAVEREQUEST", "holiday"), boss);
        assertEquals(1, delegations.list(deputy).size(), "the substitute sees it");
        assertEquals(0, delegations.list(carol).size());
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r4.id(), true, "", deputy), "delegation switched off");
        cfg.values.put(WorkflowConfigKeys.DELEGATION, true);
        assertTrue(dec.inbox(deputy).stream().anyMatch(d -> d.number().equals(r4.id())));
        var other = wf.submit("hcm.RESIGNATION", "RS-1", "1000", 0, "INR", "anna", "Resignation RS-1", Map.of()).orElseThrow();
        assertTrue(dec.inbox(deputy).stream().noneMatch(d -> d.number().equals(other.id())), "the delegation is for leave requests only");
        Doc done = dec.decide(r4.id(), true, "covering", deputy);
        assertEquals("APPROVED", done.status());
        @SuppressWarnings("unchecked") var hist = (List<Map<String, Object>>) done.data().get("history");
        assertEquals("deputy", hist.get(0).get("by"));
        assertEquals("boss", hist.get(0).get("onBehalfOf"), "who really decided and for whom is on record");
        // not their own request, and an expired delegation does not count
        var r5 = wf.submit("hcm.LEAVEREQUEST", "LR-5", "1000", 0, "INR", "deputy", "Leave LR-5", Map.of()).orElseThrow();
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r5.id(), true, "", deputy), "segregation of duties holds for a substitute");
        delegations.revoke(dg.number(), boss);
        var r6 = wf.submit("hcm.LEAVEREQUEST", "LR-6", "1000", 0, "INR", "anna", "Leave LR-6", Map.of()).orElseThrow();
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r6.id(), true, "", deputy), "revoked");
        // four eyes across a person and their substitute: boss delegates, deputy approves level 1, boss may not approve level 2
        delegations.create(new DelegationService.In(null, "deputy", from, to, null, ""), boss);
        var r7 = wf.submit("hcm.RESIGNATION", "RS-2", "1000", 0, "INR", "anna", "Resignation RS-2", Map.of()).orElseThrow();
        assertEquals("PENDING", dec.decide(r7.id(), true, "", deputy).status());
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r7.id(), true, "", boss), "boss already approved level 1 through the substitute");
        assertEquals("APPROVED", dec.decide(r7.id(), true, "", who("hr", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL2)).status());

        // 4. reminder and escalation
        cfg.values.put(WorkflowConfigKeys.ESCALATION, true);
        var r8 = wf.submit("hcm.LEAVEREQUEST", "LR-8", "1000", 0, "INR", "anna", "Leave LR-8", Map.of()).orElseThrow();
        esca.sweep("system");   // requests left open since part 1 are 100 hours old and escalate now
        assertTrue(events(e, "workflow.request.escalated").stream().noneMatch(p -> r8.id().equals(p.get("number"))), "just opened: nothing yet");
        assertTrue(events(e, "workflow.request.reminder").stream().noneMatch(p -> r8.id().equals(p.get("number"))));
        advance.accept(Duration.ofHours(25));
        // LR-6 and LR-4's siblings are older: count only what concerns LR-8 and be idempotent
        EscalationService.Result s1 = esca.sweep("system");
        assertTrue(s1.reminded() >= 1);
        assertTrue(events(e, "workflow.request.reminder").stream().anyMatch(p -> r8.id().equals(p.get("number")) && "boss".equals(p.get("approver"))));
        assertEquals(0, esca.sweep("system").reminded(), "one reminder per level");
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r8.id(), true, "", esc), "not escalated yet");
        advance.accept(Duration.ofHours(50));
        assertTrue(esca.sweep("system").escalated() >= 1);
        assertTrue(events(e, "workflow.request.escalated").stream().anyMatch(p -> r8.id().equals(p.get("number"))));
        assertEquals(0, esca.sweep("system").escalated(), "once");
        assertEquals("APPROVED", dec.decide(r8.id(), true, "escalated", esc).status(), "the escalation holder may decide");
        cfg.values.put(WorkflowConfigKeys.ESCALATION, false);
    }

    @Test void foundationsInMemory() {
        TestEnv.MutableClock clock = new TestEnv.MutableClock(java.time.Instant.parse("2026-12-09T05:00:00Z"));
        scenario(ErpEnv.inMemory(clock), clock::advance);
    }
}
