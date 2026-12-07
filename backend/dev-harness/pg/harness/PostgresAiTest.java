package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.ai.internal.AiStore;
import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The REAL JdbcAiStore (providers, routes, settings, usage log, budget sums) against PostgreSQL via the psql-backed JdbcTemplate stand-in. */
class PostgresAiTest {
    @Test void aiStoreWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        PgBackend pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try {
            Constructor<?> c = Class.forName("com.alphaxine.alphavyne.platform.ai.internal.JdbcAiStore").getDeclaredConstructor(JdbcTemplate.class);
            c.setAccessible(true);
            AiStore s = (AiStore) c.newInstance(new JdbcTemplate());
            Instant now = Instant.parse("2026-11-25T10:00:00Z");
            assertTrue(s.providers().isEmpty(), "default-deny: no provider configured");
            s.saveProvider(new AiStore.Provider("cloud", "ANTHROPIC", false, null, "claude-x", "env:ANTH_KEY", Set.of("BUSINESS_DATA"), null, null, null, 30, 2, 30, 200000));
            s.saveProvider(new AiStore.Provider("cloud", "ANTHROPIC", true, "https://p.example", "claude-y", "env:ANTH_KEY", Set.of("BUSINESS_DATA", "FINANCIAL_DATA"), "eu", "proj", "v1", 10, 1, 5, 1000));
            AiStore.Provider p = s.provider("cloud").orElseThrow();
            assertTrue(p.enabled());
            assertEquals(Set.of("BUSINESS_DATA", "FINANCIAL_DATA"), p.dataClasses());
            assertEquals("claude-y", p.model());
            assertEquals(1000, p.tokensPerDay());
            assertEquals(1, s.providers().size());

            s.setRoute("copilot", "cloud");
            assertEquals("cloud", s.routes().get("copilot"));
            s.setRoute("copilot", null);
            assertTrue(s.routes().isEmpty());

            assertTrue(s.setting("redaction.rules").isEmpty());
            s.setSetting("redaction.rules", "[]");
            s.setSetting("redaction.rules", "[1]");
            assertEquals("[1]", s.setting("redaction.rules").orElseThrow());

            s.log(new AiStore.Usage(now, "cloud", "copilot", "acc", "OK", 100, 50, 12, 2, "classes=BUSINESS_DATA"));
            s.log(new AiStore.Usage(now.plusSeconds(30), "cloud", "copilot", "acc", "DENIED", 0, 0, 0, 0, "x"));
            assertEquals(150, s.tokensSince("cloud", now.minusSeconds(60)));
            assertEquals(1, s.callsSince("cloud", now.minusSeconds(60)), "DENIED attempts are not calls");
            assertEquals(0, s.tokensSince("cloud", now.plusSeconds(60)));
            assertEquals("DENIED", s.usage(10).get(0).status());
            assertEquals(2, s.usage(10).get(1).redactions());
            System.out.println("PASS  ai store: provider upsert + data classes, routes, settings, usage log and budget sums");
        } finally {
            JdbcTemplate.BACKEND = null;
            pg.close();
        }
    }
}
