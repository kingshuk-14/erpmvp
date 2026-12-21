package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation: one {@code <schema>.record} table per module schema (created by that module's migration). */
@Repository
public class JdbcRecordStores implements RecordStores {
    private static final Pattern SCHEMA = Pattern.compile("[a-z][a-z0-9_]{1,19}");
    private final JdbcTemplate jdbc;
    private final Map<String, RecordStore> stores = new ConcurrentHashMap<>();

    public JdbcRecordStores(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public RecordStore of(String schema) {
        if (schema == null || !SCHEMA.matcher(schema).matches()) throw new IllegalArgumentException("bad schema name");
        return stores.computeIfAbsent(schema, s -> new Store(jdbc, s));
    }

    static final class Store implements RecordStore {
        private final JdbcTemplate jdbc;
        private final String t;   // schema is validated against SCHEMA, never user input
        private static final String COLS = "id, kind, number, company_code, status, partner_id, doc_date, currency, amount, data::text AS data, version, "
                + "created_by, created_at, updated_by, updated_at";

        Store(JdbcTemplate jdbc, String schema) { this.jdbc = jdbc; this.t = schema + ".record"; }

        private static Doc map(ResultSet rs, int n) throws SQLException {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) Json.parse(rs.getString("data"));
            return new Doc(rs.getLong("id"), rs.getString("kind"), rs.getString("number"), rs.getString("company_code"), rs.getString("status"),
                    rs.getString("partner_id"), rs.getObject("doc_date", LocalDate.class), rs.getString("currency"), rs.getLong("amount"), data,
                    rs.getString("created_by"), rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("updated_by"),
                    rs.getObject("updated_at", OffsetDateTime.class).toInstant(), rs.getLong("version"));
        }

        private static OffsetDateTime ts(Instant i) { return OffsetDateTime.ofInstant(i, ZoneOffset.UTC); }

        private Long tryInsert(Doc d) {
            List<Long> ids = jdbc.query("INSERT INTO " + t + " (kind, number, company_code, status, partner_id, doc_date, currency, amount, data, version, "
                            + "created_by, created_at, updated_by, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 0, ?, ?, ?, ?) "
                            + "ON CONFLICT (kind, number) DO NOTHING RETURNING id",
                    (rs, n) -> rs.getLong(1), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(),
                    Json.write(d.data()), d.createdBy(), ts(d.createdAt()), d.updatedBy(), ts(d.updatedAt()));
            return ids.isEmpty() ? null : ids.get(0);
        }

        @Override
        public Doc insert(Doc d) {
            Long id = tryInsert(d);
            if (id == null) throw new PlatformException.Conflict(d.kind() + " " + d.number() + " already exists.");
            return find(d.kind(), d.number()).orElseThrow();
        }

        @Override
        public boolean update(Doc d) {
            return jdbc.update("UPDATE " + t + " SET company_code = ?, status = ?, partner_id = ?, doc_date = ?, currency = ?, amount = ?, data = ?::jsonb, "
                            + "updated_by = ?, updated_at = ?, version = version + 1 WHERE id = ? AND version = ?",
                    d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), Json.write(d.data()), d.updatedBy(),
                    ts(d.updatedAt()), d.id(), d.version()) == 1;
        }

        @Override
        public Optional<Doc> find(String kind, String number) {
            return jdbc.query("SELECT " + COLS + " FROM " + t + " WHERE kind = ? AND number = ?", Store::map, kind, number).stream().findFirst();
        }

        @Override
        public Optional<Doc> findForUpdate(String kind, String number) {
            return jdbc.query("SELECT " + COLS + " FROM " + t + " WHERE kind = ? AND number = ? FOR UPDATE", Store::map, kind, number).stream().findFirst();
        }

        @Override
        public Doc getOrCreateForUpdate(Doc initial) {
            tryInsert(initial);
            return findForUpdate(initial.kind(), initial.number()).orElseThrow();
        }

        @Override
        public List<Doc> list(Query q) {
            StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM " + t + " WHERE 1 = 1");
            List<Object> a = new ArrayList<>();
            if (notBlank(q.kind())) { sql.append(" AND kind = ?"); a.add(q.kind()); }
            if (notBlank(q.companyCode())) { sql.append(" AND company_code = ?"); a.add(q.companyCode()); }
            if (notBlank(q.status())) { sql.append(" AND status = ?"); a.add(q.status()); }
            if (notBlank(q.partnerId())) { sql.append(" AND partner_id = ?"); a.add(q.partnerId()); }
            if (notBlank(q.dataKey())) { sql.append(" AND (data ->> ?) = ?"); a.add(q.dataKey()); a.add(q.dataValue()); }
            if (notBlank(q.text())) {
                sql.append(" AND (number ILIKE ? OR data::text ILIKE ?)");
                String like = "%" + q.text().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                a.add(like); a.add(like);
            }
            sql.append(" ORDER BY id DESC LIMIT ?");
            a.add(Math.max(1, Math.min(q.limit() <= 0 ? 200 : q.limit(), 5000)));
            long t0 = System.nanoTime();
            List<Doc> rows = jdbc.query(sql.toString(), Store::map, a.toArray());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            if (ms >= 50) com.alphaxine.alphavyne.platform.common.SlowStatements.report("list " + t + " kind=" + q.kind(), ms);   // PLATFORM-069: the sink applies the configured threshold
            return rows;
        }

        @Override
        public int deleteByData(String kind, String dataKey, String dataValue) {
            if (kind == null || kind.isBlank() || kind.startsWith("ref.") || dataKey == null || dataKey.isBlank() || dataValue == null) throw new IllegalArgumentException("Erasure deletes log kinds by one field only.");
            return jdbc.update("DELETE FROM " + t + " WHERE kind = ? AND (data ->> ?) = ?", kind, dataKey, dataValue);
        }

        @Override
        public int deleteOlderThan(String kind, Instant cutoff, String onlyStatus) {
            if (kind == null || kind.isBlank() || kind.startsWith("ref.")) throw new IllegalArgumentException("Retention deletes log kinds only.");
            if (onlyStatus != null && !onlyStatus.isBlank()) return jdbc.update("DELETE FROM " + t + " WHERE kind = ? AND created_at < ? AND status = ?", kind, ts(cutoff), onlyStatus);
            return jdbc.update("DELETE FROM " + t + " WHERE kind = ? AND created_at < ?", kind, ts(cutoff));
        }

        private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    }
}
