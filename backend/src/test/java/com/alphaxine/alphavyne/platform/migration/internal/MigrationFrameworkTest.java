package com.alphaxine.alphavyne.platform.migration.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The generic framework with a fake importer: parsing, mapping, validation report, idempotent keys, chunking, rollback, discard, permissions, CSV safety. */
class MigrationFrameworkTest {
    /** Creates "things" in a list; a row named FAIL fails at commit time, a row with qty < 0 fails validation. */
    static class Things implements ImportHandler {
        final List<String> created = new ArrayList<>();
        boolean rollbackSupported = true;
        @Override public String code() { return "THING"; }
        @Override public String module() { return "test"; }
        @Override public String title() { return "Things"; }
        @Override public String description() { return "test importer"; }
        @Override public int order() { return 1; }
        @Override public List<ImportColumn> columns() { return List.of(ImportColumn.req("name", "Thing name", "", "x"), ImportColumn.opt("qty", "Quantity", "", "1")); }
        @Override public List<String> keyColumns() { return List.of("name"); }
        @Override public String permission() { return "test.thing.import"; }
        @Override public RollbackSupport rollbackSupport() { return rollbackSupported ? RollbackSupport.DEACTIVATE : RollbackSupport.NONE; }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                if (r.opt("qty") != null) { try { if (ImportParse.whole(r.get("qty"), 0, 1000) < 0) r.error("neg"); } catch (IllegalArgumentException e) { r.error("Quantity: " + e.getMessage()); } }
                if (created.contains(r.get("name"))) r.error("exists");
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                if (r.get("name").equals("FAIL")) throw new IllegalStateException("boom");
                created.add(r.get("name"));
                r.ref("T-" + r.get("name"));
            }
        }
        @Override public void rollback(ImportContext cx, List<CommittedRow> rows) { rows.forEach(r -> created.remove(r.ref().substring(2))); }
    }

    private final TestEnv env = new TestEnv();
    private final Things things = new Things();
    private final MigrationService svc = new MigrationService(new InMemoryMigrationStore(), List.of(things), env.audit, env.clock);
    private final ImportRunner runner = new ImportRunner(svc);
    private final Principal user = TestEnv.principal("u", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "test.thing.import"), Map.of());

    private BatchView stage(String csv) { return svc.stage(new StageRequest("THING", csv, "t.csv", "label", null, null), user).batch(); }

    @Test void csvParsingHandlesQuotesSemicolonsBomAndBlankLines() {
        assertEquals(List.of(List.of("a", "b,c", "d\"e"), List.of("1", "2", "3")), Csv.parse("a,\"b,c\",\"d\"\"e\"\n\n1,2,3\n"));
        assertEquals(List.of(List.of("a", "b"), List.of("1", "2,5")), Csv.parse("﻿a;b\r\n1;2,5\r\n"));
        assertEquals("abc", Csv.norm("A-b c"));
    }

    @Test void csvDownloadsNeutraliseSpreadsheetFormulas() {
        assertTrue(Csv.cell("=HYPERLINK(\"x\")").startsWith("'") || Csv.cell("=HYPERLINK(\"x\")").startsWith("\"'"));
        assertFalse(Csv.line(List.of("+1+1", "ok")).startsWith("+"));
    }

    @Test void parsersAreStrict() {
        assertEquals(123456, ImportParse.money("1234.56", 2));
        assertEquals(1234, ImportParse.money("1234", 0));
        assertThrows(IllegalArgumentException.class, () -> ImportParse.money("1234.567", 2));
        assertThrows(IllegalArgumentException.class, () -> ImportParse.money("abc", 2));
        assertThrows(IllegalArgumentException.class, () -> ImportParse.date("01/04/2026"));
        assertEquals(2500, ImportParse.qtyMilli("2.5"));
    }

    @Test void templateAndCatalogueArePermissionGated() {
        assertEquals("name,qty\n", svc.template("THING", false, user).csv().replace("\r\n", "\n"));
        assertEquals(1, svc.importers(user).size());
        assertTrue(svc.importers(user).get(0).allowed());
        Principal nobody = TestEnv.principal("n", Set.of(), Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> svc.importers(nobody));
        Principal noImporterRight = TestEnv.principal("m", Set.of("migration.import.read", "migration.import.stage"), Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> svc.stage(new StageRequest("THING", "name\na\n", "t.csv", null, null, null), noImporterRight));
        assertThrows(PlatformException.NotFound.class, () -> svc.template("NOPE", false, user));
    }

    @Test void mappingByLabelAndExplicitMappingWork() {
        BatchView b = stage("Thing name;Quantity\nalpha;3\n");
        assertEquals(1, b.valid());
        BatchView m = svc.stage(new StageRequest("THING", "Item,Count\nbeta,4\n", "t.csv", null, Map.of("name", "Item", "qty", "Count"), null), user).batch();
        assertEquals(1, m.valid());
        assertEquals("beta", svc.rows(m.id(), null, 10, user).get(0).values().get("name"));
        assertThrows(PlatformException.class, () -> stage("foo,bar\n1,2\n"));   // required column not mapped
    }

    @Test void validationReportsRowsWithoutWriting() {
        BatchView b = stage("name,qty\na,1\nb,x\n,2\na,3\n");
        assertEquals(4, b.total());
        assertTrue(b.invalid() >= 2);
        assertTrue(things.created.isEmpty());
        assertTrue(svc.errorsCsv(b.id(), user).csv().contains("Quantity"));
        assertEquals("STAGED", b.status());
        assertThrows(PlatformException.Conflict.class, () -> runner.commit(b.id(), "ALL", 0, user));
        assertTrue(things.created.isEmpty());
    }

    @Test void commitIsIdempotentPerKeyAndRerunSkipsOrFlags() {
        BatchView b = stage("name,qty\na,1\nb,2\n");
        assertEquals("READY", b.status());
        BatchView done = runner.commit(b.id(), "ALL", 0, user);
        assertEquals("COMMITTED", done.status());
        assertEquals(List.of("a", "b"), things.created);
        BatchView again = stage("name,qty\nA,1\nc,2\n");   // key is case-insensitive
        assertEquals(1, again.duplicate());
        assertEquals(1, again.valid());
        runner.commit(again.id(), "ALL", 0, user);
        assertEquals(List.of("a", "b", "c"), things.created);
        BatchView strict = svc.stage(new StageRequest("THING", "name\na\n", "t.csv", null, null, "ERROR"), user).batch();
        assertEquals(1, strict.invalid());
        assertThrows(PlatformException.Conflict.class, () -> runner.commit(b.id(), "ALL", 0, user));   // already committed
        assertTrue(svc.resultCsv(b.id(), user).csv().contains("T-a"));
    }

    @Test void chunkedCommitProcessesInPiecesAndAFailureKeepsEarlierChunks() {
        StringBuilder sb = new StringBuilder("name\n");
        for (int i = 0; i < 5; i++) sb.append("n").append(i).append("\n");
        BatchView b = stage(sb.toString());
        assertEquals(5, runner.commit(b.id(), "CHUNK", 2, user).committed());
        BatchView f = stage("name\nok1\nok2\nFAIL\n");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> runner.commit(f.id(), "CHUNK", 2, user));
        assertEquals("boom", e.getMessage());
        BatchView after = svc.batch(f.id(), user);
        assertEquals("PARTIAL", after.status());   // the first chunk went through
        assertEquals(2, after.committed());
        assertTrue(after.lastError().contains("boom"));
    }

    @Test void failureOfASingleTransactionBatchLeavesTheBatchReadyWithTheReason() {
        BatchView f = stage("name\nFAIL\n");
        assertThrows(IllegalStateException.class, () -> runner.commit(f.id(), "ALL", 0, user));
        BatchView after = svc.batch(f.id(), user);
        assertEquals("READY", after.status());
        assertTrue(after.lastError().contains("boom"));
    }

    @Test void rollbackUndoesAndFreesTheKeysWhereSupported() {
        BatchView b = stage("name\nr1\nr2\n");
        runner.commit(b.id(), "ALL", 0, user);
        assertEquals("ROLLED_BACK", svc.rollback(b.id(), user).status());
        assertTrue(things.created.isEmpty());
        BatchView again = stage("name\nr1\n");   // key freed by the rollback
        assertEquals(1, again.valid());
        runner.commit(again.id(), "ALL", 0, user);
        things.rollbackSupported = false;
        assertThrows(PlatformException.Conflict.class, () -> svc.rollback(again.id(), user));
        assertThrows(PlatformException.Conflict.class, () -> svc.rollback(b.id(), user));   // not committed any more
    }

    @Test void discardRemovesStagedRowsAndIsAudited() {
        BatchView b = stage("name\nz\n");
        assertEquals("DISCARDED", svc.discard(b.id(), user).status());
        assertTrue(svc.rows(b.id(), null, 10, user).isEmpty());
        assertTrue(env.audit.events.stream().anyMatch(e -> e.action().equals("BATCH_DISCARDED")));
        assertThrows(PlatformException.Conflict.class, () -> runner.commit(b.id(), "ALL", 0, user));
    }

    @Test void auditRecordsStageCommitAndRollback() {
        BatchView b = stage("name\nq\n");
        runner.commit(b.id(), "ALL", 0, user);
        svc.rollback(b.id(), user);
        List<String> actions = env.audit.events.stream().map(e -> e.action()).toList();
        assertTrue(actions.containsAll(List.of("BATCH_STAGED", "BATCH_COMMITTED", "BATCH_ROLLED_BACK")), actions.toString());
    }

    @Test void limitsAreEnforced() {
        assertThrows(PlatformException.BadRequest.class, () -> stage(""));
        assertThrows(PlatformException.BadRequest.class, () -> stage("name\n"));
        assertNull(svc.demoBatches().stream().findFirst().orElse(null));
    }
}
