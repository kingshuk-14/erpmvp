package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalLinkService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-052: a signed deep link to one approval request for one approver; fail closed; usable for one decision. */
public class W2ApprovalLinkTest {
    static Principal who(String name, String... perms) { return new Principal("u-" + name, name, name, Set.of(perms), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"))); }

    @Test void linkIsForOnePersonExpiresAndEndsWithTheDecision() {
        var clock = new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z"));
        var e = ErpEnv.inMemory(clock);
        var wf = e.workflow;
        wf.createChain(new WorkflowService.ChainIn("hcm.LEAVEREQUEST", "*", "*", 0L, null, List.of(new WorkflowService.StepIn(1, WorkflowPermissions.LEVEL1, "Manager", null)), "t", true), "admin");
        var dec = new ApprovalDecisionService(wf, List.of(), e.p.audit(), e.p.clock());
        MapConfig cfg = new MapConfig();
        Map<String, String> secrets = new HashMap<>();
        var links = new ApprovalLinkService(dec, cfg, ref -> Optional.ofNullable(secrets.get(ref)), clock, e.p.audit());
        Principal anna = who("anna", WorkflowPermissions.INBOX_READ), boss = who("boss", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL1), carol = who("carol", WorkflowPermissions.INBOX_READ, WorkflowPermissions.LEVEL1);
        String req = wf.submit("hcm.LEAVEREQUEST", "LR-9", "1000", 0, "INR", "anna", "Leave LR-9", Map.of()).orElseThrow().id();
        assertThrows(PlatformException.Conflict.class, () -> links.create(req, boss), "off by default");
        cfg.put(ApprovalLinkService.ENABLED, true).put(ApprovalLinkService.HOURS, 2L);
        assertThrows(PlatformException.Conflict.class, () -> links.create(req, boss), "no signing secret: fail closed");
        secrets.put("S1", "approval-link-secret-0123456789-abcdefghij");
        cfg.put(ApprovalLinkService.SECRET_REF, "S1");
        assertThrows(PlatformException.Forbidden.class, () -> links.create(req, anna), "only someone who can decide gets a link");
        String token = (String) links.create(req, boss).get("token");
        assertEquals(req, links.open(token, boss).number());
        assertThrows(PlatformException.Forbidden.class, () -> links.open(token, carol), "made for another person");
        assertThrows(PlatformException.NotFound.class, () -> links.open(token.substring(0, token.length() - 3) + "AAA", boss), "altered signature");
        assertThrows(PlatformException.NotFound.class, () -> links.open("garbage", boss));
        secrets.put("S1", "another-secret-value-0123456789-abcdefghij");
        assertThrows(PlatformException.NotFound.class, () -> links.open(token, boss), "signed with a different secret");
        secrets.put("S1", "approval-link-secret-0123456789-abcdefghij");
        assertEquals("APPROVED", links.decide(token, true, "ok", boss).status());
        assertThrows(PlatformException.NotFound.class, () -> links.open(token, boss), "one decision only");
        String req2 = wf.submit("hcm.LEAVEREQUEST", "LR-10", "1000", 0, "INR", "anna", "Leave LR-10", Map.of()).orElseThrow().id();
        String t2 = (String) links.create(req2, boss).get("token");
        clock.advance(Duration.ofHours(3));
        assertTrue(assertThrows(PlatformException.NotFound.class, () -> links.open(t2, boss)).getMessage().contains("expired"));
    }
}
