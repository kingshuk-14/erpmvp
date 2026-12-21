package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.internal.AccessStore;
import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.lang.reflect.Constructor;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wave 1: the REAL JdbcAccessStore (activity, sessions, group mapping, access reviews) and the recursive composite-role permission query against PostgreSQL. */
class PostgresW1Test {
    @Test void accessStoreAndCompositeRolesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        JdbcTemplate.BACKEND = new PgBackend(db);
        JdbcTemplate jdbc = new JdbcTemplate();
        Constructor<?> ci = Class.forName("com.alphaxine.alphavyne.platform.iam.internal.JdbcIamStore").getDeclaredConstructor(JdbcTemplate.class);
        ci.setAccessible(true);
        IamStore iam = (IamStore) ci.newInstance(jdbc);
        Constructor<?> ca = Class.forName("com.alphaxine.alphavyne.platform.iam.internal.JdbcAccessStore").getDeclaredConstructor(JdbcTemplate.class);
        ca.setAccessible(true);
        AccessStore acc = (AccessStore) ca.newInstance(jdbc);
        Instant t0 = Instant.parse("2026-11-25T10:00:00.123456Z");
        String u1 = UUID.randomUUID().toString(), u2 = UUID.randomUUID().toString();
        iam.insertUser(new IamStore.User(u1, "w1.a", "A", null, "x", "LOCAL", true, 0, null, t0));
        iam.insertUser(new IamStore.User(u2, "w1.b", "B", null, "x", "LOCAL", true, 0, null, t0));

        // composite roles: C includes B includes A; the user holds only C
        iam.upsertPermissions(List.of(new PermissionDef("w1.a.read", "a"), new PermissionDef("w1.b.read", "b"), new PermissionDef("w1.c.read", "c")));
        for (String r : List.of("W1_A", "W1_B", "W1_C")) iam.insertRole(new IamStore.Role(r, r, "", false));
        iam.setRolePermissions("W1_A", Set.of("w1.a.read"));
        iam.setRolePermissions("W1_B", Set.of("w1.b.read"));
        iam.setRolePermissions("W1_C", Set.of("w1.c.read"));
        iam.setUserRoles(u1, Set.of("W1_C"));
        assertEquals(Set.of("w1.c.read"), iam.permissionsOfUser(u1));
        iam.setRoleIncludes("W1_C", Set.of("W1_B"));
        iam.setRoleIncludes("W1_B", Set.of("W1_A"));
        assertEquals(Set.of("w1.a.read", "w1.b.read", "w1.c.read"), iam.permissionsOfUser(u1));
        assertEquals(Set.of("W1_B"), iam.roleIncludes().get("W1_C"));
        assertEquals(Set.of("w1.a.read", "w1.b.read"), iam.effectiveRolePermissions().get("W1_B"));
        iam.setRoleIncludes("W1_C", Set.of());
        assertEquals(Set.of("w1.c.read"), iam.permissionsOfUser(u1));

        // user settings (iam V6)
        Constructor<?> cs = Class.forName("com.alphaxine.alphavyne.platform.iam.internal.JdbcSettingsStore").getDeclaredConstructor(JdbcTemplate.class);
        cs.setAccessible(true);
        com.alphaxine.alphavyne.platform.iam.internal.SettingsStore set = (com.alphaxine.alphavyne.platform.iam.internal.SettingsStore) cs.newInstance(jdbc);
        set.save(u1, "VIEW", "mine", "{\"q\":\"a\"}", false, t0);
        set.save(u1, "VIEW", "mine", "{\"q\":\"b\"}", false, t0.plusSeconds(1));
        set.save(u2, "VIEW", "pub", "{\"q\":\"c\"}", true, t0);
        assertEquals(2, set.visible(u1, "VIEW").size(), "own + shared");
        assertEquals(1, set.visible(u2, "VIEW").size(), "the other user's private view is not visible");
        assertTrue(set.find(u1, "VIEW", "mine").orElseThrow().data().contains("b"));
        assertTrue(set.delete(set.find(u1, "VIEW", "mine").orElseThrow().id()));

        // partner change requests (masterdata V3)
        Constructor<?> cp = Class.forName("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcPartnerChangeStore").getDeclaredConstructor(JdbcTemplate.class);
        cp.setAccessible(true);
        com.alphaxine.alphavyne.platform.masterdata.internal.PartnerChangeStore pc = (com.alphaxine.alphavyne.platform.masterdata.internal.PartnerChangeStore) cp.newInstance(jdbc);
        var ch = pc.insert("BP0000001", "maker", t0, "{\"name\":\"X\"}");
        assertTrue(ch.id() > 0);
        assertEquals(1, pc.list("PENDING", 10).size());
        assertTrue(pc.decide(ch.id(), "APPROVED", "checker", t0.plusSeconds(5), null));
        assertFalse(pc.decide(ch.id(), "REJECTED", "checker", t0.plusSeconds(6), "x"), "already decided");
        assertEquals("APPROVED", pc.find(ch.id()).orElseThrow().status());
        assertEquals(0, pc.list("PENDING", 10).size());

        // activity
        acc.recordLogin(u1, t0);
        acc.recordLogin(u1, t0.plusSeconds(60));
        acc.recordFailure(u1, t0.plusSeconds(90));
        AccessStore.Activity a = acc.activity().get(u1);
        assertEquals(2, a.loginCount());
        assertEquals(t0.plusSeconds(60), a.lastLoginAt());
        assertEquals(t0.plusSeconds(90), a.lastFailedAt());

        // sessions
        String sid = UUID.randomUUID().toString();
        acc.insertSession(new AccessStore.Session(sid, u1, t0, t0, t0.plusSeconds(3600), null, null, null));
        acc.touchSession(sid, t0.plusSeconds(120));
        assertEquals(t0.plusSeconds(120), acc.session(sid).orElseThrow().lastSeenAt());
        assertEquals(1, acc.sessions(true, t0.plusSeconds(200), 10).size());
        assertTrue(acc.revokeSession(sid, "admin", t0.plusSeconds(130), "ADMIN"));
        assertFalse(acc.revokeSession(sid, "admin", t0.plusSeconds(131), "ADMIN"), "already revoked");
        assertEquals(0, acc.sessions(true, t0.plusSeconds(200), 10).size());
        assertEquals(1, acc.sessions(false, t0.plusSeconds(200), 10).size());
        assertEquals(1, acc.deleteSessionsEndedBefore(t0.plusSeconds(99999)));

        // group mapping
        acc.setGroupRoles("g1", Set.of("W1_A", "W1_B"));
        acc.setGroupRoles("g1", Set.of("W1_A"));
        assertEquals(Map.of("g1", Set.of("W1_A")), acc.groupRoles());

        // access review
        AccessStore.Campaign c = acc.insertCampaign(new AccessStore.Campaign(0, "Q4", "OPEN", LocalDate.parse("2026-12-31"), "admin", t0, null, null));
        assertTrue(c.id() > 0);
        acc.insertItems(List.of(new AccessStore.Item(0, c.id(), u1, "w1.a", "w1.b", "{\"roles\":[\"W1_C\"]}", "PENDING", null, null, null),
                new AccessStore.Item(0, c.id(), u2, "w1.b", "w1.a", "{}", "PENDING", null, null, null)));
        List<AccessStore.Item> items = acc.items(c.id());
        assertEquals(2, items.size());
        long id = items.get(0).id();
        assertTrue(acc.decide(id, "REVOKED", "w1.b", t0, "left"));
        assertFalse(acc.decide(id, "CONFIRMED", "w1.b", t0, null), "already decided");
        assertEquals("REVOKED", acc.item(id).orElseThrow().decision());
        acc.closeCampaign(c.id(), "admin", t0.plusSeconds(5));
        assertEquals("CLOSED", acc.campaign(c.id()).orElseThrow().status());
        assertEquals(1, acc.campaigns().size());

        // shared rate limiter (ops V2): one advisory lock per key, window pruning, switch off = null
        var cfg = new com.alphaxine.alphavyne.gapw1.W1RateCfg();
        Constructor<?> cr = Class.forName("com.alphaxine.alphavyne.platform.ops.internal.JdbcRateLimitStore").getDeclaredConstructor(JdbcTemplate.class, com.alphaxine.alphavyne.platform.config.api.ConfigApi.class);
        cr.setAccessible(true);
        var rl = (com.alphaxine.alphavyne.platform.common.ratelimit.RateLimitStore) cr.newInstance(jdbc, cfg);
        com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow.useShared(null);
        assertEquals(null, rl.hit("b", "k", 2, 1000, 10_000), "off by default");
        cfg.on = true;
        assertEquals(Boolean.TRUE, rl.hit("b", "k", 2, 1000, 10_000));
        assertEquals(Boolean.TRUE, rl.hit("b", "k", 2, 1000, 10_100));
        assertEquals(Boolean.FALSE, rl.hit("b", "k", 2, 1000, 10_200), "third hit inside the window");
        assertEquals(Boolean.TRUE, rl.hit("b", "k", 2, 1000, 11_050), "the first hit left the window");
        assertEquals(Boolean.TRUE, rl.hit("b", "other", 2, 1000, 10_200), "keys are independent");
        assertEquals(Boolean.TRUE, rl.hit("b2", "k", 2, 1000, 10_200), "buckets are independent");

        // iam retention counts and closed-campaign purge
        assertEquals(1, acc.countCampaignsClosedBefore(t0.plusSeconds(99999)));
        assertEquals(1, acc.deleteCampaignsClosedBefore(t0.plusSeconds(99999)));
        assertEquals(0, acc.campaigns().size());
        assertEquals(0, acc.items(c.id()).size(), "items go with the campaign");
    }
}
