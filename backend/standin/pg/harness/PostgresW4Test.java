package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import com.alphaxine.alphavyne.plm.internal.config.PlmW4Config;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Reports;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Service;
import com.alphaxine.alphavyne.wm.api.WmW4;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Service;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave W4 Plant Maintenance, Product Lifecycle and Warehouse migrations (V2 of each) and the W4 services' queries on a REAL PostgreSQL: shape checks, unique indexes, jsonb lookups. */
class PostgresW4Test {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    boolean refused(Runnable r) {
        pg.begin();
        try { r.run(); pg.commit(); return false; } catch (RuntimeException e) { pg.rollback(); return true; }
    }

    void ok(Runnable r) { pg.begin(); try { r.run(); pg.commit(); } catch (RuntimeException e) { pg.rollback(); throw e; } }

    static String rec(String schema, String kind, String number, String status, String data) {
        return "INSERT INTO " + schema + ".record (kind, number, status, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', '" + status + "', '" + data + "'::jsonb, 't', now(), 't', now())";
    }

    @Test void gapWave4MigrationsAndQueriesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 4 PM/PLM/WM checks against real PostgreSQL");
    }

    void scenario() {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:30:00Z"), ZoneOffset.UTC);
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();

        step("pm V2: a malformed measuring point, a second point of the same name on the equipment and a second active equipment BOM are refused by the database", () -> {
            assertTrue(refused(() -> pg.run(rec("pm", "MEASPOINT", "MPT-X1", "ACTIVE", "{\"equipment\":\"EQ-1\",\"name\":\"Temp\",\"pointKind\":\"WRONG\"}"))));
            ok(() -> pg.run(rec("pm", "MEASPOINT", "MPT-1", "ACTIVE", "{\"equipment\":\"EQ-1\",\"name\":\"Temp\",\"pointKind\":\"MEASUREMENT\"}")));
            assertTrue(refused(() -> pg.run(rec("pm", "MEASPOINT", "MPT-2", "ACTIVE", "{\"equipment\":\"EQ-1\",\"name\":\"temp\",\"pointKind\":\"MEASUREMENT\"}"))), "case-insensitive name per equipment");
            ok(() -> pg.run(rec("pm", "MEASPOINT", "MPT-3", "ACTIVE", "{\"equipment\":\"EQ-2\",\"name\":\"Temp\",\"pointKind\":\"COUNTER\"}")));
            assertTrue(refused(() -> pg.run(rec("pm", "MEASDOC", "MSD-X", "RECORDED", "{\"point\":\"MPT-1\"}"))), "reading missing");
            ok(() -> pg.run(rec("pm", "EQUIPBOM", "EBM-1", "ACTIVE", "{\"equipment\":\"EQ-1\"}")));
            assertTrue(refused(() -> pg.run(rec("pm", "EQUIPBOM", "EBM-2", "ACTIVE", "{\"equipment\":\"EQ-1\"}"))), "one active BOM per equipment");
            ok(() -> pg.run("UPDATE pm.record SET status = 'RETIRED' WHERE number = 'EBM-1'"));
            ok(() -> pg.run(rec("pm", "EQUIPBOM", "EBM-2", "ACTIVE", "{\"equipment\":\"EQ-1\"}")));
        });

        step("plm V2: a document link of an unknown object type, a second active link of the same document and object and a document class without a name are refused; the reports read the real jsonb", () -> {
            assertTrue(refused(() -> pg.run(rec("plm", "DOCLINK", "DL-X", "ACTIVE", "{\"document\":\"DOC-1\",\"objectType\":\"WRONG\",\"objectKey\":\"M1\"}"))));
            ok(() -> pg.run(rec("plm", "DOCLINK", "DL-1", "ACTIVE", "{\"document\":\"DOC-1\",\"objectType\":\"MATERIAL\",\"objectKey\":\"M1\"}")));
            assertTrue(refused(() -> pg.run(rec("plm", "DOCLINK", "DL-2", "ACTIVE", "{\"document\":\"DOC-1\",\"objectType\":\"MATERIAL\",\"objectKey\":\"M1\"}"))));
            ok(() -> pg.run("UPDATE plm.record SET status = 'REMOVED' WHERE number = 'DL-1'"));
            ok(() -> pg.run(rec("plm", "DOCLINK", "DL-2", "ACTIVE", "{\"document\":\"DOC-1\",\"objectType\":\"MATERIAL\",\"objectKey\":\"M1\"}")));
            assertTrue(refused(() -> pg.run(rec("plm", "ref.DOC_CLASS", "RUNBOOK", "ACTIVE", "{}"))));
            PlmW4Reports reports = new PlmW4Reports(records, new PlmW4Service(records, config, clock), clock);
            List<Map<String, Object>> links = reports.links("MATERIAL", "M1", null);
            assertEquals(1, links.size()); assertEquals("DL-2", links.get(0).get("link"));
        });

        step("wm V2: shape checks of loading, requirement, warehouse and dock; the door slot query and the requirement rules run on the real tables", () -> {
            assertTrue(refused(() -> pg.run(rec("wm", "LOADING", "LD-X", "PLANNED", "{\"plant\":\"1010\"}"))));
            assertTrue(refused(() -> pg.run(rec("wm", "ref.DOCK", "D-X", "ACTIVE", "{\"name\":\"x\",\"dockKind\":\"GATE\"}"))));
            assertTrue(refused(() -> pg.run(rec("wm", "ref.WAREHOUSE", "WH-X", "ACTIVE", "{\"name\":\"x\",\"plant\":\"1010\"}"))));
            ok(() -> pg.run(rec("wm", "ref.DOCK", "D1", "ACTIVE", "{\"name\":\"Door 1\",\"dockKind\":\"DOOR\",\"plant\":\"1010\"}")));
            ok(() -> pg.run(rec("wm", "LOADING", "LD-1", "PLANNED", "{\"plant\":\"1010\",\"storageLocation\":\"0002\",\"reference\":\"DL-1\",\"door\":\"D1\",\"plannedAt\":\"2026-12-11T09:00\",\"slotMinutes\":60}")));
            ok(() -> pg.run(rec("wm", "BIN", "BIN-1", "ACTIVE", "{\"plant\":\"1010\",\"storageLocation\":\"0002\",\"binCode\":\"A1\",\"storageType\":\"STO\",\"loc\":\"1010|0002\",\"key\":\"1010|0002|A1\"}")));
            config.values.put(WmW4.CFG_LOADING, true);
            config.values.put(WmW4.CFG_TRANSFER_REQ, true);
            WmW4Service rules = new WmW4Service(records, config, clock);
            Doc clash = new Doc(0, WmW4.LOADING, "LD-2", null, "PLANNED", null, null, null, 0, Map.of("plant", "1010", "storageLocation", "0002", "reference", "DL-2", "door", "D1", "plannedAt", "2026-12-11T09:30", "slotMinutes", 30L), "t", Instant.now(clock), "t", Instant.now(clock), 0);
            assertThrows(PlatformException.Conflict.class, () -> rules.loadingSave(clash));
            Doc free = new Doc(0, WmW4.LOADING, "LD-3", null, "PLANNED", null, null, null, 0, Map.of("plant", "1010", "storageLocation", "0002", "reference", "DL-2", "door", "D1", "plannedAt", "2026-12-11T10:00", "slotMinutes", 30L), "t", Instant.now(clock), "t", Instant.now(clock), 0);
            assertEquals("LD-3", rules.loadingSave(free).number());
            Doc req = new Doc(0, WmW4.TRANSFER_REQ, "TR-1", null, "OPEN", null, null, null, 0, Map.of("plant", "1010", "storageLocation", "0002", "material", "M1", "qty", 2L), "t", Instant.now(clock), "t", Instant.now(clock), 0);
            assertEquals("TR-1", rules.requirementSave(req).number());
            Doc elsewhere = new Doc(0, WmW4.TRANSFER_REQ, "TR-2", null, "OPEN", null, null, null, 0, Map.of("plant", "1010", "storageLocation", "9999", "material", "M1", "qty", 2L), "t", Instant.now(clock), "t", Instant.now(clock), 0);
            assertThrows(PlatformException.Invalid.class, () -> rules.requirementSave(elsewhere));
        });
    }
}
