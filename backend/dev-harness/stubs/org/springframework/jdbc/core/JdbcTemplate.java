package org.springframework.jdbc.core;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.dao.DataAccessException;

/**
 * Stand-in for Spring's JdbcTemplate. Two modes:
 *  - default: it never touches a database. It RECORDS every statement it is asked to run (see harness.SqlCapture, which PREPAREs
 *    them against a real PostgreSQL) and returns empty / zero results.
 *  - with {@link #BACKEND} set (harness.PgBackend): statements are executed on a real PostgreSQL through one persistent psql session;
 *    parameters are inlined as properly quoted literals and result rows are exposed through a java.sql.ResultSet proxy, so the real
 *    Jdbc* repositories (SQL, row mapping, parameter types) run against the real schema, triggers included.
 */
public class JdbcTemplate {
    public static final List<String> LOG = Collections.synchronizedList(new ArrayList<>());

    /** Runs one SQL text on a database. Returns the result set (columns + text cells, null = SQL NULL) and the affected-row count. */
    public interface Backend { Result run(String sql) throws DataAccessException; }
    public record Result(List<String> columns, List<String[]> rows, int count) {}
    public static volatile Backend BACKEND;
    /** A backend for the current thread only (one psql session per thread, as one pooled connection per request): used by the concurrency tests; null = use {@link #BACKEND}. */
    public static final ThreadLocal<Backend> THREAD_BACKEND = new ThreadLocal<>();

    public <T> List<T> query(String sql, RowMapper<T> m, Object... args) throws DataAccessException {
        LOG.add(sql);
        List<T> out = new ArrayList<>();
        if (BACKEND == null) return out;
        Result r = run(sql, args);
        try {
            for (int i = 0; i < r.rows().size(); i++) out.add(m.mapRow(rs(r, i), i));
        } catch (SQLException e) { throw new DataAccessException(e.getMessage()); }
        return out;
    }

    public void query(String sql, RowCallbackHandler h, Object... args) throws DataAccessException {
        LOG.add(sql);
        if (BACKEND == null) return;
        Result r = run(sql, args);
        try {
            for (int i = 0; i < r.rows().size(); i++) h.processRow(rs(r, i));
        } catch (SQLException e) { throw new DataAccessException(e.getMessage()); }
    }

    @SuppressWarnings("unchecked")
    public <T> T queryForObject(String sql, Class<T> t, Object... args) throws DataAccessException {
        LOG.add(sql);
        if (BACKEND == null) {
            if (t == Long.class) return (T) Long.valueOf(0);
            if (t == Integer.class) return (T) Integer.valueOf(0);
            return null;
        }
        Result r = run(sql, args);
        if (r.rows().size() != 1) throw new DataAccessException("Incorrect result size: expected 1, actual " + r.rows().size());
        String v = r.rows().get(0)[0];
        if (v == null) return null;
        if (t == Long.class) return (T) Long.valueOf(v);
        if (t == Integer.class) return (T) Integer.valueOf(v);
        if (t == Boolean.class) return (T) Boolean.valueOf(v.equals("t") || v.equals("true"));
        if (t == BigDecimal.class) return (T) new BigDecimal(v);
        return (T) v;
    }

    public <T> T queryForObject(String sql, RowMapper<T> m, Object... args) throws DataAccessException {
        LOG.add(sql);
        if (BACKEND == null) return null;
        Result r = run(sql, args);
        if (r.rows().size() != 1) throw new DataAccessException("Incorrect result size: expected 1, actual " + r.rows().size());
        try { return m.mapRow(rs(r, 0), 0); } catch (SQLException e) { throw new DataAccessException(e.getMessage()); }
    }

    public int update(String sql, Object... args) throws DataAccessException {
        LOG.add(sql);
        if (BACKEND == null) return 1;
        return run(sql, args).count();
    }

    public int[] batchUpdate(String sql, List<Object[]> batch) throws DataAccessException {
        LOG.add(sql);
        if (BACKEND == null) return new int[0];
        int[] out = new int[batch.size()];
        for (int i = 0; i < out.length; i++) out[i] = run(sql, batch.get(i)).count();
        return out;
    }

    // ---- real execution support ------------------------------------------------------------------------------------------

    private static final String ARG_TYPES_FILE = System.getenv("AV_ARGTYPES");
    private static final java.util.Set<String> SEEN_TYPES = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** When AV_ARGTYPES names a file, every distinct (sql, Java argument classes) executed against a real database is appended to it
     *  (db-tests/jdbc-typed.sh then PREPAREs each with the PostgreSQL types the real JDBC driver would send). */
    private static void recordTypes(String sql, Object[] args) {
        if (ARG_TYPES_FILE == null) return;
        StringBuilder t = new StringBuilder();
        for (Object a : args) t.append(t.length() == 0 ? "" : ",").append(a == null ? "null" : a.getClass().getName());
        String line = sql.replace("\t", " ").replace("\n", " ") + "\t" + t;
        if (!SEEN_TYPES.add(line)) return;
        try { java.nio.file.Files.writeString(java.nio.file.Path.of(ARG_TYPES_FILE), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private static Result run(String sql, Object[] args) {
        recordTypes(sql, args == null ? new Object[0] : args);
        Backend b = THREAD_BACKEND.get();
        return (b != null ? b : BACKEND).run(inline(sql, args == null ? new Object[0] : args));
    }

    /** Replaces each ? outside string literals by a quoted literal (standard_conforming_strings is on, so only ' needs doubling). */
    static String inline(String sql, Object[] args) {
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        int a = 0;
        for (int i = 0; i < sql.length(); i++) {
            char ch = sql.charAt(i);
            if (ch == '\'') quoted = !quoted;
            if (ch == '?' && !quoted) {
                if (a >= args.length) throw new DataAccessException("Missing parameter " + (a + 1) + " for: " + sql);
                sb.append(literal(args[a++]));
            } else sb.append(ch);
        }
        if (a != args.length) throw new DataAccessException("Statement has " + a + " placeholders but " + args.length + " arguments: " + sql);
        return sb.toString();
    }

    static String literal(Object v) {
        if (v == null) return "NULL";
        if (v instanceof Long || v instanceof Integer || v instanceof Short) return v.toString();
        if (v instanceof BigDecimal b) return b.toPlainString();
        if (v instanceof Boolean b) return b ? "true" : "false";
        if (v instanceof LocalDate d) return "'" + d + "'::date";
        if (v instanceof OffsetDateTime o) return "'" + o + "'::timestamptz";
        if (v instanceof Instant i) return "'" + i + "'::timestamptz";
        if (v instanceof Timestamp t) return "'" + t.toInstant() + "'::timestamptz";
        if (v instanceof String s) {
            if (s.indexOf('\0') >= 0) throw new DataAccessException("NUL in string parameter");
            return "'" + s.replace("'", "''") + "'";
        }
        throw new DataAccessException("Unsupported parameter type " + v.getClass().getName());
    }

    private static ResultSet rs(Result r, int row) {
        String[] cells = r.rows().get(row);
        boolean[] wasNull = {false};
        InvocationHandler h = (proxy, method, a) -> {
            String n = method.getName();
            if (n.equals("wasNull")) return wasNull[0];
            if (n.equals("close") || n.equals("next")) return n.equals("next") ? false : null;
            if (n.equals("toString")) return "ResultSetProxy" + r.columns();
            if (a == null || a.length == 0) throw new UnsupportedOperationException("ResultSet." + n + " is not supported by the harness proxy");
            int idx;
            if (a[0] instanceof Integer i) idx = i - 1;
            else {
                idx = -1;
                for (int c = 0; c < r.columns().size(); c++) if (r.columns().get(c).equalsIgnoreCase((String) a[0])) idx = c;
                if (idx < 0) throw new SQLException("Column " + a[0] + " not in result " + r.columns());
            }
            String v = cells[idx];
            wasNull[0] = v == null;
            Class<?> want = a.length > 1 && a[1] instanceof Class<?> k ? k : null;
            switch (n) {
                case "getString": return v;
                case "getLong": return v == null ? 0L : Long.parseLong(v);
                case "getInt": return v == null ? 0 : Integer.parseInt(v);
                case "getShort": return v == null ? (short) 0 : Short.parseShort(v);
                case "getBoolean": return v != null && (v.equals("t") || v.equals("true"));
                case "getBigDecimal": return v == null ? null : new BigDecimal(v);
                case "getTimestamp": return v == null ? null : Timestamp.from(offset(v).toInstant());
                case "getDate": return v == null ? null : java.sql.Date.valueOf(v);
                case "getObject":
                    if (v == null) return null;
                    if (want == null || want == Object.class || want == String.class) return v;
                    if (want == LocalDate.class) return LocalDate.parse(v);
                    if (want == OffsetDateTime.class) return offset(v);
                    if (want == Instant.class) return offset(v).toInstant();
                    if (want == Long.class) return Long.valueOf(v);
                    if (want == Integer.class) return Integer.valueOf(v);
                    if (want == BigDecimal.class) return new BigDecimal(v);
                    if (want == Boolean.class) return v.equals("t");
                    throw new SQLException("getObject(" + want + ") is not supported by the harness proxy");
                default: throw new UnsupportedOperationException("ResultSet." + n + " is not supported by the harness proxy");
            }
        };
        return (ResultSet) Proxy.newProxyInstance(JdbcTemplate.class.getClassLoader(), new Class<?>[] {ResultSet.class}, h);
    }

    /** psql prints timestamptz as "2026-11-19 09:30:00.123456+00" (session time zone is forced to UTC). */
    static OffsetDateTime offset(String v) {
        String s = v.replace(' ', 'T');
        int plus = Math.max(s.lastIndexOf('+'), s.lastIndexOf('-'));
        if (plus > 10) {
            String off = s.substring(plus);
            if (off.length() == 3) s = s.substring(0, plus) + off + ":00";
        } else s = s + "Z";
        return OffsetDateTime.parse(s).withOffsetSameInstant(ZoneOffset.UTC);
    }
}
