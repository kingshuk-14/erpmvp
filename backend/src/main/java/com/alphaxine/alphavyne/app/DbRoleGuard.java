package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Start-up check that the application's own database user cannot run DDL (WP-12, A-246). A replica that does not migrate (mode skip) must run as
 * a DML-only role; the one-shot migration job (mode only) is the only process that holds a DDL-capable role. Runs before any other runner.
 *
 * <p>PostgreSQL rules used instead of attempting DDL: CREATE TABLE needs CREATE on the schema; ALTER/DROP need ownership (directly or through
 * role membership) or superuser; CREATE SCHEMA needs CREATE on the database. Each is a catalogue question the role can answer about itself, so the
 * check changes nothing in the database. {@code db-tests/db-roles.sh} proves the answers against a real DML-only role and an owner role.
 */
@Component
@Order(-100)
public class DbRoleGuard implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DbRoleGuard.class);

    /** One row per reason the current user could run DDL. The single parameter is a comma-separated list of schema names (the module schemas plus public). */
    static final String DDL_CAPABILITY_SQL =
            "SELECT 'is a superuser' FROM pg_roles WHERE rolname = current_user AND rolsuper "
            + "UNION ALL SELECT 'has CREATE on the database' WHERE has_database_privilege(current_database(), 'CREATE') "
            + "UNION ALL SELECT 'has CREATE on schema ' || nspname FROM pg_namespace WHERE nspname IN (SELECT unnest(string_to_array(?, ','))) AND has_schema_privilege(nspname, 'CREATE') "
            + "UNION ALL SELECT 'owns schema ' || nspname FROM pg_namespace WHERE nspname IN (SELECT unnest(string_to_array(?, ','))) AND pg_has_role(nspowner, 'USAGE') "
            + "UNION ALL SELECT 'owns table ' || schemaname || '.' || tablename FROM pg_tables WHERE schemaname IN (SELECT unnest(string_to_array(?, ','))) AND pg_has_role(tableowner::name, 'USAGE')";

    private final JdbcTemplate jdbc;
    private final java.util.Set<String> profiles;
    private final String migrationsMode;

    public DbRoleGuard(JdbcTemplate jdbc, @Value("${spring.profiles.active:}") String profiles, @Value("${alphavyne.migrations.mode:on-start}") String migrationsMode) {
        this.jdbc = jdbc;
        this.profiles = DeploymentGuard.parseProfiles(profiles);
        this.migrationsMode = migrationsMode;
    }

    /** Reasons the connected user could run DDL; empty when it is a plain DML role. */
    public static List<String> ddlReasons(JdbcTemplate jdbc) {
        String schemas = String.join(",", DatabaseMigrations.MODULES) + ",public";
        return jdbc.query(DDL_CAPABILITY_SQL, (rs, n) -> rs.getString(1), schemas, schemas, schemas);
    }

    @Override
    public void run(ApplicationArguments args) {
        String mig = migrationsMode == null ? "" : migrationsMode.trim().toLowerCase();
        if (DeploymentGuard.isDev(profiles) || !mig.equals("skip")) return;   // dev, or the process that is allowed to migrate
        List<String> reasons = ddlReasons(jdbc);
        String refusal = DeploymentGuard.ddlViolation(profiles, migrationsMode, reasons);
        if (refusal != null) throw new IllegalStateException(refusal);
        log.info("Database role check passed: the runtime user cannot run DDL");
    }
}
