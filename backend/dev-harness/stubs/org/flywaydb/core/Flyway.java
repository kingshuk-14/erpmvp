package org.flywaydb.core;

import javax.sql.DataSource;

public class Flyway {
    public static FluentConfiguration configure() { return new FluentConfiguration(); }
    public org.flywaydb.core.api.output.MigrateResult migrate() { throw new UnsupportedOperationException("Flyway stub"); }
    public static class FluentConfiguration {
        public FluentConfiguration dataSource(DataSource d) { return this; }
        public FluentConfiguration schemas(String... s) { return this; }
        public FluentConfiguration defaultSchema(String s) { return this; }
        public FluentConfiguration createSchemas(boolean b) { return this; }
        public FluentConfiguration table(String s) { return this; }
        public FluentConfiguration locations(String... s) { return this; }
        public Flyway load() { return new Flyway(); }
    }
}
