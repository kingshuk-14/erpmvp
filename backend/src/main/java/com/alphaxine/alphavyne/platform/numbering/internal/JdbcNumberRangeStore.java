package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcNumberRangeStore implements NumberRangeStore {
    static final String COLS = "id, object_key, scope, fiscal_year, prefix, pad_length, next_value, max_value, active, description, version";
    static final String Q_LIST = "SELECT " + COLS + " FROM numbering.number_range ORDER BY object_key, scope, fiscal_year";
    static final String Q_FIND = "SELECT " + COLS + " FROM numbering.number_range WHERE id = ?";
    static final String Q_INSERT = "INSERT INTO numbering.number_range (object_key, scope, fiscal_year, prefix, pad_length, "
            + "next_value, max_value, active, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
    static final String Q_UPDATE = "UPDATE numbering.number_range SET prefix = ?, pad_length = ?, next_value = ?, max_value = ?, "
            + "active = ?, description = ?, version = version + 1 WHERE id = ? AND version = ?";
    static final String Q_NEXT = "SELECT numbering.next_number(?, ?, ?)";

    private final JdbcTemplate jdbc;

    JdbcNumberRangeStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static NumberRange map(ResultSet rs, int n) throws SQLException {
        return new NumberRange(rs.getLong("id"), rs.getString("object_key"), rs.getString("scope"), rs.getInt("fiscal_year"),
                rs.getString("prefix"), rs.getInt("pad_length"), rs.getLong("next_value"), rs.getLong("max_value"),
                rs.getBoolean("active"), rs.getString("description"), rs.getInt("version"));
    }

    @Override public List<NumberRange> list() { return jdbc.query(Q_LIST, JdbcNumberRangeStore::map); }

    @Override public Optional<NumberRange> find(long id) { return jdbc.query(Q_FIND, JdbcNumberRangeStore::map, id).stream().findFirst(); }

    @Override public NumberRange insert(NumberRange r) {
        Long id = jdbc.queryForObject(Q_INSERT, Long.class, r.objectKey(), r.scope(), r.fiscalYear(), r.prefix(),
                r.padLength(), r.nextValue(), r.maxValue(), r.active(), r.description());
        return find(id).orElseThrow();
    }

    @Override public boolean update(NumberRange r) {
        return jdbc.update(Q_UPDATE, r.prefix(), r.padLength(), r.nextValue(), r.maxValue(), r.active(), r.description(),
                r.id(), r.version()) == 1;
    }

    /** The SQL function takes the row lock, so concurrent callers queue and a rollback returns the number. */
    @Override public String next(String objectKey, String scope, int fiscalYear) {
        try {
            return jdbc.queryForObject(Q_NEXT, String.class, objectKey, scope, fiscalYear);
        } catch (DataAccessException e) {
            String m = String.valueOf(e.getMostSpecificCause().getMessage()).lines().findFirst().orElse("");
            if (m.contains("number range") || m.contains("Number range")) {
                throw new PlatformException.Invalid(m.replaceFirst("^ERROR:\\s*", ""));
            }
            throw e;
        }
    }
}
