package com.alphaxine.alphavyne.gapw3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.gapw1.W1ImportersTest;
import com.alphaxine.alphavyne.hcm.internal.migration.HcmW3Importers;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.KitEnv;
import com.alphaxine.alphavyne.platform.records.internal.QueryExpand;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalChainImporter;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.internal.AuditService;
import com.alphaxine.alphavyne.platform.audit.internal.AuditRetention;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAuditStore;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Gap wave 3, platform side: importers (PLATFORM-075) and the other platform rows built in this wave. Demo-labelled data only. */
public class W3PlatformTest {
    @Test void approvalChainImporterReadsGroupAndMode() {
        KitEnv k = new KitEnv();
        ApprovalChainImporter imp = new ApprovalChainImporter(k.workflow);
        ImportRow ok = W1ImportersTest.row(1, "docType", "tst.ORDER", "steps", "1:workflow.approval.level1:G1:ANY;2:workflow.approval.level2:G1:ANY;3:workflow.approval.level3");
        ImportRow badMode = W1ImportersTest.row(2, "docType", "tst.ORDER", "steps", "1:workflow.approval.level1:G1:SOME");
        ImportRow modeNoGroup = W1ImportersTest.row(3, "docType", "tst.ORDER", "steps", "1:workflow.approval.level1::ANY");
        ImportRow plain = W1ImportersTest.row(4, "docType", "tst.ORDER", "company", "2000", "steps", "1:workflow.approval.level1");
        imp.validate(W1ImportersTest.cx(null), List.of(ok, badMode, modeNoGroup, plain));
        assertTrue(ok.ok(), String.valueOf(ok.errors()));
        assertFalse(badMode.ok());
        assertFalse(modeNoGroup.ok());
        assertTrue(plain.ok(), "the old syntax still works");
        imp.commit(W1ImportersTest.cx(KitEnv.user("admin")), List.of(ok));
        var steps = (List<?>) k.workflow.chains().get(0).data().get("steps");
        assertEquals("G1", ((java.util.Map<?, ?>) steps.get(0)).get("group"));
        assertEquals("ANY", ((java.util.Map<?, ?>) steps.get(1)).get("mode"));
    }

    @Test void hcmCandidateAndSkillImporters() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var cand = new HcmW3Importers.Candidate(e.engine);
        var skill = new HcmW3Importers.EmployeeSkill(e.engine);
        ImportRow ok = W1ImportersTest.row(1, "name", "Imp Candidate (demo)", "email", "imp@example.invalid", "source", "other");
        ImportRow bad = W1ImportersTest.row(2, "name", "No Source (demo)", "email", "ns@example.invalid", "source", "NOWHERE");
        cand.validate(W1ImportersTest.cx(e.user), List.of(ok, bad));
        assertTrue(ok.ok(), String.valueOf(ok.errors()));
        assertFalse(bad.ok());
        cand.commit(W1ImportersTest.cx(e.user), List.of(ok));
        var c = e.engine.get("hcm", "CANDIDATE", ok.ref(), e.user);
        assertFalse(Boolean.TRUE.equals(c.data().get("nurtureConsent")), "consent is never imported");
        ImportRow sk = W1ImportersTest.row(3, "employee", "EE-NOPE", "skill", "JAVA", "level", "9", "source", "SELF");
        skill.validate(W1ImportersTest.cx(e.user), List.of(sk));
        assertFalse(sk.ok(), "unknown employee or skill is refused");
        assertEquals("hcm.candidate.import", cand.permission());
    }

    @Test void queryExpandReadsLinkedDocumentsAsTheCaller() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        e.p.config().values.put("hcm.attendance.enabled", true);
        var emp = e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Exp Person (demo)", "companyCode", "1000", "costCentre", "CC-1", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01"), null);
        e.create("hcm", "ATTENDANCE", ErpEnv.m("employee", emp.number(), "date", "2026-11-17", "mode", "OFFICE"), null);
        var page = e.engine.list("hcm", "ATTENDANCE", com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ATTENDANCE").limit(10), e.user);
        assertEquals(1, page.size());
        Map<String, Object> x = QueryExpand.expand(e.engine, "hcm", "ATTENDANCE", page, "employee", e.user);
        Map<?, ?> target = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) x.get("employee")).get("documents")).get(emp.number());
        assertEquals("Exp Person (demo)", ((Map<?, ?>) target.get("data")).get("name"));
        Principal nobody = new Principal("u9", "nobody", "Nobody", Set.of("hcm.attendance.read"), Map.of("COMPANY_CODE", Set.of("*")));
        Map<String, Object> y = QueryExpand.expand(e.engine, "hcm", "ATTENDANCE", page, "employee", nobody);
        assertTrue(((Map<?, ?>) y.get("employee")).containsKey("denied"), "a target the caller may not read is reported, not included");
        assertThrows(PlatformException.Invalid.class, () -> QueryExpand.expand(e.engine, "hcm", "ATTENDANCE", page, "mode", e.user), "only links can be expanded");
        assertThrows(PlatformException.Invalid.class, () -> QueryExpand.expand(e.engine, "hcm", "ATTENDANCE", page, "a,b,c,d", e.user));
    }

    @Test void auditFiltersExportSecuritySummaryAndRetention() {
        var clock = new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z"));
        var store = new InMemoryAuditStore();
        var svc = new AuditService(store, clock);
        svc.record(AuditEvent.of("alice", "iam", "LOGIN_FAILED", "user", "alice"));
        svc.record(AuditEvent.of("alice", "iam", "LOGIN_FAILED", "user", "alice"));
        svc.record(AuditEvent.of("bob", "iam", "ROLE_ASSIGNED", "user", "carol"));
        svc.record(AuditEvent.of("bob", "mm", "PO_CREATED", "po", "=HYPERLINK(\"x\")").withDetail("=1+1"));
        assertEquals(2, svc.query("iam", null, null, null, "LOGIN", null, null, 50).size(), "action prefix");
        assertEquals(0, svc.query("iam", null, null, null, null, "2026-12-10", null, 50).size(), "from is inclusive and after today");
        assertEquals(4, svc.query(null, null, null, null, null, "2026-12-09", "2026-12-09", 50).size(), "to is inclusive: the whole day");
        assertThrows(PlatformException.Invalid.class, () -> svc.query(null, null, null, null, null, "09-12-2026", null, 50));
        String csv = svc.exportCsv("auditor", "mm", null, null, null, null, null, null, 100);
        assertTrue(csv.contains("\"'=HYPERLINK"), "a spreadsheet formula is neutralised");
        assertTrue(csv.contains("\"'=1+1\""));
        assertEquals(1, svc.query("audit", null, null, null, "AUDIT_EXPORTED", null, null, 10).size(), "the export is itself audited");
        var sum = svc.securitySummary(7);
        assertEquals(3L, ((Map<?, ?>) sum.get("totals")).values().stream().mapToLong(v -> (Long) v).sum(), "login failures and the role change");
        assertEquals(2L, ((Map<?, ?>) sum.get("failedByUser")).get("alice"));
        // retention: nothing younger than 90 days is ever removed, whatever the cutoff asked
        var target = new AuditRetention(store);
        assertEquals("audit.retention_days", target.configKey());
        assertEquals(0L, target.eligible(Instant.now().minusSeconds(30L * 86400)), "inside the floor: nothing is eligible");
        assertEquals(0L, target.purge(Instant.now().minusSeconds(30L * 86400)));
        assertEquals(0L, target.purge(Instant.now().minusSeconds(200L * 86400)), "old enough but nothing is that old");
    }

    private static Principal who(String login, String... perms) { return new Principal("u-" + login, login, login, Set.of(perms), Map.of("COMPANY_CODE", Set.of("*"))); }

    @Test void consentAndDataSubjectRequests() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var dpo = who("dpo", "privacy.privacyreq.create", "privacy.privacyreq.read", "privacy.privacyreq.handle", "privacy.consent.create", "privacy.consent.read", "privacy.consent.withdraw", "privacy.purpose.update", "privacy.notice.update");
        var sub = e.engine;
        assertThrows(PlatformException.Conflict.class, () -> sub.create("privacy", "PRIVACYREQ", ErpEnv.m("subject", "anna", "requestType", "ACCESS", "receivedOn", "2026-12-01", "channel", "EMAIL"), null, dpo), "off by default");
        e.p.config().values.put("privacy.requests.enabled", true);
        e.p.config().values.put("privacy.consent.enabled", true);
        e.p.config().values.put("privacy.request.response_days", 30L);
        var r = sub.create("privacy", "PRIVACYREQ", ErpEnv.m("subject", "anna", "requestType", "ACCESS", "receivedOn", "2026-10-20", "channel", "EMAIL"), null, dpo);
        assertEquals("2026-11-19", r.data().get("dueOn"), "30 days from receipt");
        assertThrows(PlatformException.Invalid.class, () -> sub.create("privacy", "PRIVACYREQ", ErpEnv.m("subject", "anna", "requestType", "ACCESS", "receivedOn", "2027-01-01", "channel", "EMAIL"), null, dpo));
        sub.transition("privacy", "PRIVACYREQ", r.number(), "verify", Map.of("identityNote", "Known mailbox and employee number"), dpo);
        var done = sub.transition("privacy", "PRIVACYREQ", r.number(), "start", Map.of(), dpo);
        assertEquals("IN_PROGRESS", done.status());
        var overdue = new com.alphaxine.alphavyne.platform.privacy.internal.PrivacyHooks.Requests(e.p.records(), new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z"))).overdue();
        assertEquals(1, ((List<?>) overdue.get("overdue")).size());
        assertEquals(20L, ((Map<?, ?>) ((List<?>) overdue.get("overdue")).get(0)).get("daysLate"));
        var closed = sub.transition("privacy", "PRIVACYREQ", r.number(), "complete", Map.of("outcome", "Export sent"), dpo);
        assertEquals("2026-12-09", closed.data().get("closedOn"));
        assertEquals(0, ((List<?>) new com.alphaxine.alphavyne.platform.privacy.internal.PrivacyHooks.Requests(e.p.records(), new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z"))).overdue().get("overdue")).size());
        // consent: purpose and notice must exist; the notice must be valid on the day; one live consent per person and purpose
        e.refs.create("privacy", "PURPOSE", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("CAREERNEWS", true, ErpEnv.m("name", "Career news (demo)", "legalBasis", "CONSENT", "description", "E-mail about openings")), dpo);
        e.refs.create("privacy", "NOTICE", new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("N1", true, ErpEnv.m("version", "1", "language", "en", "effectiveFrom", "2026-11-01", "reference", "DOC-1")), dpo);
        assertThrows(PlatformException.Invalid.class, () -> sub.create("privacy", "CONSENT", ErpEnv.m("subject", "raj", "purpose", "NOPE", "notice", "N1", "givenOn", "2026-11-05", "channel", "WEB"), null, dpo));
        assertThrows(PlatformException.Invalid.class, () -> sub.create("privacy", "CONSENT", ErpEnv.m("subject", "raj", "purpose", "CAREERNEWS", "notice", "N1", "givenOn", "2026-10-05", "channel", "WEB"), null, dpo), "the notice was not valid yet");
        var c = sub.create("privacy", "CONSENT", ErpEnv.m("subject", "raj", "purpose", "CAREERNEWS", "notice", "N1", "givenOn", "2026-11-05", "channel", "WEB"), null, dpo);
        assertThrows(PlatformException.Invalid.class, () -> sub.create("privacy", "CONSENT", ErpEnv.m("subject", "raj", "purpose", "CAREERNEWS", "notice", "N1", "givenOn", "2026-11-06", "channel", "WEB"), null, dpo), "already given");
        var w = sub.transition("privacy", "CONSENT", c.number(), "withdraw", Map.of("reason", "asked by mail"), dpo);
        assertEquals("WITHDRAWN", w.status());
        assertEquals("2026-12-09", w.data().get("withdrawnOn"));
    }

    @Test void drillLogRequiresASecondPersonAndShowsAge() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var ops = who("ops", "ops.drill.create", "ops.drill.read", "ops.drill.signoff");
        var hook = new com.alphaxine.alphavyne.platform.privacy.internal.OpsDrillHook(e.p.records(), e.p.config(), e.p.clock());
        assertThrows(PlatformException.Conflict.class, () -> e.engine.create("ops", "DRILL", ErpEnv.m("drillType", "BACKUP_RESTORE", "heldOn", "2026-12-01", "result", "PASSED", "evidence", "T-1"), null, ops), "off by default");
        e.p.config().values.put("ops.drill.enabled", true);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("ops", "DRILL", ErpEnv.m("drillType", "BACKUP_RESTORE", "heldOn", "2026-12-01", "result", "FAILED", "evidence", "T-1"), null, ops), "findings are required unless it passed");
        var d = e.engine.create("ops", "DRILL", ErpEnv.m("drillType", "BACKUP_RESTORE", "heldOn", "2026-11-09", "result", "PASSED", "rpoMinutes", 15L, "rtoMinutes", 120L, "evidence", "T-2"), null, ops);
        assertThrows(PlatformException.Forbidden.class, () -> e.engine.transition("ops", "DRILL", d.number(), "signoff", Map.of(), ops), "not the recorder");
        e.engine.transition("ops", "DRILL", d.number(), "signoff", Map.of(), new Principal("u2", "second", "Second", Set.of("ops.drill.signoff", "ops.drill.read"), Map.of("COMPANY_CODE", Set.of("*"))));
        assertTrue(hook.indicators().isEmpty(), "no maximum age set: no indicator");
        e.p.config().values.put("ops.drill.max_age_days", 20L);
        var ind = hook.indicators().get(0);
        assertEquals(30L, ind.value());
        assertEquals(com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity.WARNING, ind.severity(), "older than 20 days");
    }

    @Test void administratorIndicatorShowsTheSingleAdministratorRisk() {
        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        var iam = new com.alphaxine.alphavyne.platform.testsupport.InMemoryIamStore();
        var sec = new com.alphaxine.alphavyne.platform.testsupport.InMemorySecurityStore();
        var cfg = new com.alphaxine.alphavyne.p2p.P2pEnv.FakeConfig();
        for (var k : new com.alphaxine.alphavyne.platform.iam.internal.IamConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        var ind = new com.alphaxine.alphavyne.platform.iam.internal.IamAdminIndicator(iam, sec, cfg);
        iam.insertRole(new com.alphaxine.alphavyne.platform.iam.internal.IamStore.Role("ADMIN", "Administrator", "", true));
        iam.insertUser(new com.alphaxine.alphavyne.platform.iam.internal.IamStore.User("a1", "admin1", "Admin One", null, null, "LOCAL", true, 0, null, now));
        iam.setUserRoles("a1", Set.of("ADMIN"));
        var one = ind.indicators();
        assertEquals(1L, one.get(0).value());
        assertEquals(com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity.WARNING, one.get(0).severity(), "a single administrator is the lock-out risk of A-740");
        assertEquals(1L, one.get(1).value(), "and it has no MFA");
        iam.insertUser(new com.alphaxine.alphavyne.platform.iam.internal.IamStore.User("a2", "admin2", "Admin Two", null, null, "LOCAL", true, 0, null, now));
        iam.setUserRoles("a2", Set.of("ADMIN"));
        assertEquals(com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity.OK, ind.indicators().get(0).severity());
        cfg.values.put("iam.admins.minimum", 0L);
        iam.setUserRoles("a2", Set.of());
        assertEquals(com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity.OK, ind.indicators().get(0).severity(), "0 = never warn");
    }
}
