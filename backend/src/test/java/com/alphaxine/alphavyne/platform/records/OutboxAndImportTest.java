package com.alphaxine.alphavyne.platform.records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.iam.internal.SodService;
import com.alphaxine.alphavyne.platform.masterdata.internal.ImportService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OutboxAndImportTest {
    static final class Collecting implements EventSubscriber {
        final List<String> got = new ArrayList<>();
        int failTimes = 0;
        @Override public String name() { return "collector"; }
        @Override public boolean accepts(String topic) { return topic.startsWith("tst."); }
        @Override public void handle(String topic, String company, Map<String, Object> payload) {
            if (failTimes-- > 0) throw new IllegalStateException("downstream unavailable");
            got.add(topic + "@" + company);
        }
    }

    @Test void eventsAreDeliveredOnceToMatchingSubscribers() {
        KitEnv k = new KitEnv();
        Collecting c = new Collecting();
        k.subscribers.add(c);
        k.outbox.publish("tst.order.created", "1000", Map.of("n", 1L));
        k.outbox.publish("other.thing", "1000", Map.of());
        assertEquals(new OutboxService.Result(2, 0, 0), k.outbox.dispatch(100));
        assertEquals(List.of("tst.order.created@1000"), c.got);
        assertEquals(new OutboxService.Result(0, 0, 0), k.outbox.dispatch(100), "delivered events are not delivered again");
        assertEquals(2, k.outbox.list("DONE", 10).size());
    }

    @Test void failingEventsAreRetriedThenParkedAsDeadAndCanBeRequeued() {
        KitEnv k = new KitEnv();
        Collecting c = new Collecting();
        c.failTimes = 100;
        k.subscribers.add(c);
        k.outbox.publish("tst.x", null, Map.of());
        for (int i = 0; i < OutboxService.MAX_ATTEMPTS - 1; i++) assertEquals(1, k.outbox.dispatch(10).failed());
        assertEquals(1, k.outbox.dispatch(10).dead());
        assertEquals(1, k.outbox.list("DEAD", 10).size());
        assertTrue(String.valueOf(k.outbox.list("DEAD", 10).get(0).data().get("error")).contains("downstream unavailable"));
        c.failTimes = 0;
        assertEquals(1, k.outbox.retryDead());
        assertEquals(1, k.outbox.dispatch(10).delivered());
    }

    // ---- CSV import ---------------------------------------------------------------------------------------------------

    @Test void csvParserHandlesQuotesCommasNewlinesAndBom() {
        TestEnv env = new TestEnv();
        ImportService imp = new ImportService(env.masterData);
        ImportService.Report r = imp.run("MATERIAL", "﻿description,materialType,baseUom\r\n\"Bolt, M8 \"\"zinc\"\"\",RAW,KG\r\n\"two\nlines\",RAW,KG\r\n", true, "t");
        assertEquals(2, r.valid());
        assertEquals(0, r.invalid());
    }

    @Test void dryRunValidatesEveryRowAndWritesNothing() {
        TestEnv env = new TestEnv();
        ImportService imp = new ImportService(env.masterData);
        String csv = "kind,name,country,email,roles\nORGANISATION,Alpha Ltd (test),IN,a@x.example,VENDOR|CUSTOMER\nORGANISATION,,IN,bad-email,VENDOR\nPERSON,Beta (test),india,,\nORGANISATION,Alpha Ltd (test),IN,a@x.example,VENDOR\n";
        ImportService.Report r = imp.run("BUSINESS_PARTNER", csv, true, "t");
        assertTrue(r.dryRun());
        assertEquals(4, r.rows());
        assertEquals(1, r.valid());
        assertEquals(3, r.invalid());
        assertTrue(String.join("|", r.results().get(1).errors()).contains("Name"));
        assertTrue(String.join("|", r.results().get(1).errors()).contains("Email"));
        assertTrue(String.join("|", r.results().get(2).errors()).contains("Country"));
        assertTrue(r.results().get(3).errors().get(0).contains("Duplicate"));
        assertEquals(0, env.masterData.partners("", null, 100).size(), "dry run creates nothing");
    }

    @Test void aRealRunIsAllOrNothingAndNumbersTheCreatedRecords() {
        TestEnv env = new TestEnv();
        ImportService imp = new ImportService(env.masterData);
        ImportService.Report bad = imp.run("BUSINESS_PARTNER", "kind,name,roles\nORGANISATION,Good (test),VENDOR\nORGANISATION,,VENDOR\n", false, "t");
        assertEquals(0, bad.created());
        assertEquals(0, env.masterData.partners("", null, 100).size());
        ImportService.Report ok = imp.run("BUSINESS_PARTNER", "kind,name,roles\nORGANISATION,Good (test),VENDOR\nORGANISATION,Second (test),CUSTOMER\n", false, "t");
        assertFalse(ok.dryRun());
        assertEquals(2, ok.created());
        assertEquals(2, env.masterData.partners("", null, 100).size());
        assertTrue(ok.results().get(0).created().startsWith("BP"));
    }

    @Test void importRejectsUnknownColumnsEntitiesAndEmptyFiles() {
        TestEnv env = new TestEnv();
        ImportService imp = new ImportService(env.masterData);
        assertThrows(PlatformException.BadRequest.class, () -> imp.run("MATERIAL", "description,colour\nx,red\n", true, "t"));
        assertThrows(PlatformException.BadRequest.class, () -> imp.run("VENDOR", "a\n1\n", true, "t"));
        assertThrows(PlatformException.BadRequest.class, () -> imp.run("MATERIAL", "", true, "t"));
        assertThrows(PlatformException.BadRequest.class, () -> imp.run("MATERIAL", "description,materialType,baseUom\n", true, "t"));
        assertThrows(PlatformException.BadRequest.class, () -> imp.run("MATERIAL", "description,description\nx,y\n", true, "t"));
    }

    // ---- segregation of duties ---------------------------------------------------------------------------------------

    @Test void sodReportsViolatingUsersAndRolesAndEnforcementVetoesChanges() {
        TestEnv env = new TestEnv();
        var rs = new com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores();
        SodService sod = new SodService(rs, env.iamStore, env.iam, env.config, env.audit, env.clock);
        sod.create(new SodService.RuleIn("sod-a", "fi.journal.post", "fi.journal.reverse", "post vs reverse", true), "admin");
        assertThrows(PlatformException.Invalid.class, () -> sod.create(new SodService.RuleIn("sod-b", "fi.journal.post", "no.such.perm", "", true), "admin"));
        env.iam.createRole("MIXED", "Mixed", "", "admin");
        env.iam.setRolePermissions("MIXED", List.of("fi.journal.post", "fi.journal.reverse"), "admin");   // enforcement off: allowed, but reported
        env.user("alice", List.of("MIXED"), Map.of("COMPANY_CODE", List.of("1000")));
        env.user("root", List.of("ADMIN"), Map.of());
        var v = sod.violations();
        assertTrue(v.stream().anyMatch(x -> x.subjectType().equals("ROLE") && x.subject().equals("MIXED")));
        assertTrue(v.stream().anyMatch(x -> x.subjectType().equals("USER") && x.subject().equals("alice") && x.note().contains("MIXED")));
        assertTrue(v.stream().anyMatch(x -> x.subject().equals("root") && x.note().contains("ADMIN")), "ADMIN is reported with a note, not hidden");
        // switch enforcement on
        env.config.saveDraft("iam.sod.enforce", "*", true, "on", "admin");
        env.config.activate("iam.sod.enforce", "*", 1, "admin");
        env.iam.createRole("POSTER", "Poster", "", "admin");
        env.iam.setRolePermissions("POSTER", List.of("fi.journal.post"), "admin");
        env.iam.createRole("REVERSER", "Reverser", "", "admin");
        env.iam.setRolePermissions("REVERSER", List.of("fi.journal.reverse"), "admin");
        var bob = env.user("bob", List.of("POSTER"), Map.of());
        var userId = env.iam.users().stream().filter(u -> u.username().equals("bob")).findFirst().orElseThrow().id();
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> env.iam.updateUser(userId, new com.alphaxine.alphavyne.platform.iam.internal.IamService.UserUpdate(null, null, null, List.of("POSTER", "REVERSER"), null), "admin")).getMessage().contains("Segregation of duties"));
        assertThrows(PlatformException.Invalid.class, () -> env.iam.setRolePermissions("POSTER", List.of("fi.journal.post", "fi.journal.reverse"), "admin"));
        env.iam.updateUser(userId, new com.alphaxine.alphavyne.platform.iam.internal.IamService.UserUpdate(null, null, null, List.of("REVERSER"), null), "admin");   // a non-conflicting change still works
        sod.setActive("SOD-A", false, "admin");
        env.iam.setRolePermissions("POSTER", List.of("fi.journal.post", "fi.journal.reverse"), "admin");   // rule off: allowed
    }
}
