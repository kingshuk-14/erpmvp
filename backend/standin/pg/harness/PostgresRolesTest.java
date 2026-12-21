package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.app.DbRoleGuard;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * WP-12 item 6 against real PostgreSQL 16 with the REAL role script (deploy/postgres/roles.sql): the migration role owns the schema objects,
 * the runtime role is DML-only, and the REAL app.DbRoleGuard tells them apart. Needs db-tests/db-roles.sh (roles AV_MIG / AV_RT, database AV_PG_DB).
 */
class PostgresRolesTest {
    @Test void runtimeRoleCannotRunDdlAndTheGuardSaysSo() throws Exception {
        String db = System.getenv("AV_PG_DB"), mig = System.getenv("AV_MIG"), rt = System.getenv("AV_RT");
        if (db == null || mig == null || rt == null) throw new IllegalStateException("AV_PG_DB, AV_MIG and AV_RT are not set; run db-tests/db-roles.sh");
        PgBackend pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        JdbcTemplate jdbc = new JdbcTemplate();
        try {
            // superuser: capable of DDL
            List<String> su = DbRoleGuard.ddlReasons(jdbc);
            assertTrue(su.contains("is a superuser"), su.toString());

            // migration role: owns tables and schemas, can create
            pg.run("SET ROLE " + mig);
            List<String> m = DbRoleGuard.ddlReasons(jdbc);
            assertTrue(m.stream().anyMatch(x -> x.startsWith("owns table ")), m.toString());
            assertTrue(m.stream().anyMatch(x -> x.startsWith("owns schema ")), m.toString());
            assertTrue(m.stream().anyMatch(x -> x.startsWith("has CREATE on schema ")), m.toString());
            pg.run("CREATE TABLE fi.av_after_roles(id int PRIMARY KEY)");   // a "future migration" object

            // runtime role: DML only
            pg.run("SET ROLE " + rt);
            List<String> r = DbRoleGuard.ddlReasons(jdbc);
            assertTrue(r.isEmpty(), "runtime role must not be able to run DDL: " + r);
            assertThrows(DataAccessException.class, () -> pg.run("CREATE TABLE fi.av_probe(i int)"), "runtime user cannot CREATE TABLE");
            assertThrows(DataAccessException.class, () -> pg.run("CREATE TABLE public.av_probe(i int)"));
            assertThrows(DataAccessException.class, () -> pg.run("ALTER TABLE iam.security_policy ADD COLUMN x int"));
            assertThrows(DataAccessException.class, () -> pg.run("DROP TABLE iam.security_policy"));
            assertThrows(DataAccessException.class, () -> pg.run("TRUNCATE iam.security_policy"));
            assertThrows(DataAccessException.class, () -> pg.run("CREATE SCHEMA av_probe"));
            pg.run("INSERT INTO iam.security_policy(key, value, updated_by, updated_at) VALUES ('av.test', '1', 'roles-test', now())");
            assertEquals(1, pg.run("UPDATE iam.security_policy SET value = '2' WHERE key = 'av.test'").count());
            assertEquals(1, pg.run("DELETE FROM iam.security_policy WHERE key = 'av.test'").count());
            assertEquals(0, pg.run("SELECT * FROM fi.av_after_roles").rows().size(), "default privileges cover tables created after the roles script ran");
            pg.run("INSERT INTO fi.av_after_roles VALUES (1)");

            // PLATFORM-073: the runtime role cannot delete audit rows itself, not even with the purge flag set; it can only call the guarded function (90-day floor)
            pg.run("INSERT INTO audit.event(at, actor, module, action) VALUES (now() - interval '200 days', 'roles-test', 'audit', 'OLD_EVENT')");
            assertThrows(DataAccessException.class, () -> pg.run("DELETE FROM audit.event WHERE actor = 'roles-test'"));
            pg.run("SELECT set_config('audit.purge_allowed', 'on', false)");
            assertThrows(DataAccessException.class, () -> pg.run("DELETE FROM audit.event WHERE actor = 'roles-test'"));
            pg.run("SELECT set_config('audit.purge_allowed', 'off', false)");
            assertThrows(DataAccessException.class, () -> pg.run("SELECT audit.purge_before(now() - interval '10 days')"));
            assertEquals("1", pg.rows("SELECT audit.purge_before(now() - interval '100 days')").get(0)[0]);

            // the guard (decision + SQL together)
            new DbRoleGuard(jdbc, "json-logs", "skip").run(null);                         // runtime user, skip: passes
            pg.run("SET ROLE " + mig);
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> new DbRoleGuard(jdbc, "json-logs", "skip").run(null));
            assertTrue(e.getMessage().contains("runtime database user can run DDL"), e.getMessage());
            new DbRoleGuard(jdbc, "json-logs", "only").run(null);                         // the migration job may hold DDL rights
            new DbRoleGuard(jdbc, "dev", "skip").run(null);                               // dev: not checked
            pg.run("RESET ROLE");
            System.out.println("PASS  database roles: runtime user is DML-only (CREATE/ALTER/DROP/TRUNCATE/CREATE SCHEMA refused), default privileges cover new tables, DbRoleGuard refuses a DDL-capable runtime user");
            assertFalse(DbRoleGuard.ddlReasons(jdbc).isEmpty());
        } finally {
            JdbcTemplate.BACKEND = null;
            pg.close();
        }
    }
}
