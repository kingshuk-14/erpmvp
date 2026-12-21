package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowConfigKeys;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService.StepIn;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-048: parallel approval levels (any-of, all-of), default off. */
public class W1ParallelApprovalTest {
    static Principal who(String n, String... perms) { return new Principal("u-" + n, n, n, Set.of(perms), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"))); }

    @Test void parallelLevels() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(java.time.Instant.parse("2026-12-09T05:00:00Z")));
        var cfg = e.p.config();
        for (var k : new WorkflowConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        var wf = e.workflow;
        wf.setCollaborators(List.of(), cfg, e.outboxService);
        var dec = new ApprovalDecisionService(wf, List.of(), e.p.audit(), e.p.clock());
        Principal a = who("a", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL1), b = who("b", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL2), d = who("d", WorkflowPermissions.INBOX_READ, WorkflowPermissions.CHAIN_READ);
        wf.createChain(new WorkflowService.ChainIn("tst.ALL", "*", "*", 0L, null, List.of(new StepIn(1, WorkflowPermissions.LEVEL1, "Line", null, "G", "ALL"), new StepIn(2, WorkflowPermissions.LEVEL2, "Finance", null, "G", "ALL"), new StepIn(3, WorkflowPermissions.CHAIN_READ, "Final")), "t", true), "admin");
        wf.createChain(new WorkflowService.ChainIn("tst.ANY", "*", "*", 0L, null, List.of(new StepIn(1, WorkflowPermissions.LEVEL1, "Line", null, "G", "ANY"), new StepIn(2, WorkflowPermissions.LEVEL2, "Finance", null, "G", "ANY"), new StepIn(3, WorkflowPermissions.CHAIN_READ, "Final")), "t", true), "admin");

        // off: the group is ignored and the levels run one after another
        var r0 = wf.submit("tst.ALL", "D-0", "1000", 0, "INR", "maker", "t", Map.of()).orElseThrow();
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r0.id(), true, "", b), "level 2 cannot go first while the switch is off");
        assertEquals("PENDING", dec.decide(r0.id(), true, "", a).status());
        assertEquals(2L, Data.lng(wf.requests("PENDING").get(0).data(), "currentLevel"));

        // on, all-of: either order, both needed, then the final step
        cfg.values.put(WorkflowConfigKeys.PARALLEL, true);
        var r1 = wf.submit("tst.ALL", "D-1", "1000", 0, "INR", "maker", "t", Map.of()).orElseThrow();
        assertEquals("PENDING", dec.decide(r1.id(), true, "", b).status());
        assertEquals(1L, Data.lng(doc(wf, r1.id()).data(), "currentLevel"), "level 1 is still open");
        assertThrows(PlatformException.Forbidden.class, () -> dec.decide(r1.id(), true, "", b), "the same person cannot approve the group twice");
        assertEquals("PENDING", dec.decide(r1.id(), true, "", a).status());
        assertEquals(3L, Data.lng(doc(wf, r1.id()).data(), "currentLevel"));
        assertEquals("APPROVED", dec.decide(r1.id(), true, "", d).status());

        // any-of: the first approval completes the group
        var r2 = wf.submit("tst.ANY", "D-2", "1000", 0, "INR", "maker", "t", Map.of()).orElseThrow();
        dec.decide(r2.id(), true, "", b);
        assertEquals(3L, Data.lng(doc(wf, r2.id()).data(), "currentLevel"));
        assertEquals("APPROVED", dec.decide(r2.id(), true, "", d).status());

        // a rejection by either ends it
        var r3 = wf.submit("tst.ALL", "D-3", "1000", 0, "INR", "maker", "t", Map.of()).orElseThrow();
        assertEquals("REJECTED", dec.decide(r3.id(), false, "no", b).status());

        // validation
        assertThrows(PlatformException.Invalid.class, () -> wf.createChain(new WorkflowService.ChainIn("tst.BAD1", "*", "*", 0L, null, List.of(new StepIn(1, WorkflowPermissions.LEVEL1, "x", null, "G", "ALL"), new StepIn(2, WorkflowPermissions.LEVEL2, "y"), new StepIn(3, WorkflowPermissions.CHAIN_READ, "z", null, "G", "ALL")), "t", true), "admin"), "groups are consecutive");
        assertThrows(PlatformException.Invalid.class, () -> wf.createChain(new WorkflowService.ChainIn("tst.BAD2", "*", "*", 0L, null, List.of(new StepIn(1, WorkflowPermissions.LEVEL1, "x", null, "G", "ALL"), new StepIn(2, WorkflowPermissions.LEVEL2, "y", null, "G", "ANY")), "t", true), "admin"), "one mode per group");
    }

    private static Doc doc(WorkflowService wf, String number) { return wf.requests(null).stream().filter(x -> x.number().equals(number)).findFirst().orElseThrow(); }
}
