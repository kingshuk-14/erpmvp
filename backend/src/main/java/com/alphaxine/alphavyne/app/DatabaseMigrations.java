package com.alphaxine.alphavyne.app;

import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Runs Flyway once per module: each module owns a PostgreSQL schema, a migration folder
 * (db/migration/&lt;module&gt;) and its own flyway_schema_history table. Order matters only for FKs across
 * schemas, and there are none (modules reference each other through their api, not through SQL).
 */
@Component
@Order(0)
public class DatabaseMigrations implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DatabaseMigrations.class);
    static final List<String> MODULES = List.of("audit", "masterdata", "numbering", "iam", "org", "config", "documents", "fi", "workflow", "events", "mm", "wm", "src", "crm", "sd", "plm", "pp", "qm", "co", "pm", "ps", "hcm", "ewm", "tm", "migration", "mail", "ops", "notify", "privacy", "calendar");

    /**
     * alphavyne.migrations.mode:
     *   on-start  (default) every replica migrates at start-up. Safe with several replicas: Flyway takes a PostgreSQL advisory lock per
     *             schema history table, so concurrent starters wait and then find nothing to do. Readiness is not reported until this runner has finished.
     *   skip      do not migrate (use when a pre-upgrade Job has already run, so replicas start fast and need only DML rights)
     *   only      migrate, then exit with status 0 (the Helm pre-upgrade Job / compose "migrate" service)
     */
    public enum Mode { ON_START, SKIP, ONLY;
        public static Mode parse(String s) {
            switch (s == null ? "" : s.trim().toLowerCase()) {
                case "", "on-start": return ON_START;
                case "skip": return SKIP;
                case "only": return ONLY;
                default: throw new IllegalArgumentException("alphavyne.migrations.mode must be on-start, skip or only (was '" + s + "')");
            }
        }
    }

    private final DataSource dataSource;
    private final Mode mode;

    public DatabaseMigrations(DataSource dataSource, @Value("${alphavyne.migrations.mode:on-start}") String mode) { this.dataSource = dataSource; this.mode = Mode.parse(mode); }

    @Override
    public void run(ApplicationArguments args) {
        if (mode == Mode.SKIP) { log.info("Schema migrations skipped (alphavyne.migrations.mode=skip)"); return; }
        for (String m : MODULES) {
            var result = Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(m)
                    .defaultSchema(m)
                    .createSchemas(true)
                    .table("flyway_schema_history")
                    .locations("classpath:db/migration/" + m)
                    .load()
                    .migrate();
            log.info("Schema {}: {} migration(s) applied", m, result.migrationsExecuted);
        }
        if (mode == Mode.ONLY) { log.info("Migrations finished; exiting (alphavyne.migrations.mode=only)"); System.exit(0); }
    }
}
