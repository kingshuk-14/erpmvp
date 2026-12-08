package com.alphaxine.alphavyne.fi.internal.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Concurrency choice (specification WP-02): a ROW LOCK on the counter. {@link #lock} first inserts the row if absent ({@code ON CONFLICT DO NOTHING}, so two first-time callers do not fail on the
 * primary key) and then runs {@code SELECT ... FOR UPDATE}. The caller decides and posts while holding the lock and the lock is released by the commit or rollback of the caller's own transaction,
 * which is also the transaction of the posting. An atomic upsert returning the new total was the alternative; it cannot be used here because the decision (does this payment cross the threshold, how
 * much is covered by a certificate) depends on the total BEFORE this payment. {@link #add} is a single relative UPDATE, so it is atomic even on its own.
 */
@Repository
public class JdbcTdsPositionStore implements TdsPositionStore {
    private static final String COLUMNS = "SELECT company_code, party, direction, tds_code, tax_year, ytd_base_minor, ytd_deducted_minor, cert_base_minor, version FROM fi.tds_position";
    private final JdbcTemplate jdbc;

    public JdbcTdsPositionStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getString("company_code"), rs.getString("party"), rs.getString("direction"), rs.getString("tds_code"), rs.getString("tax_year"),
                rs.getLong("ytd_base_minor"), rs.getLong("ytd_deducted_minor"), rs.getLong("cert_base_minor"), rs.getLong("version"));
    }

    @Override
    public Row lock(String companyCode, String party, String direction, String code, String taxYear) {
        jdbc.update("INSERT INTO fi.tds_position (company_code, party, direction, tds_code, tax_year) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", companyCode, party, direction, code, taxYear);
        List<Row> r = jdbc.query(COLUMNS + " WHERE company_code = ? AND party = ? AND direction = ? AND tds_code = ? AND tax_year = ? FOR UPDATE", JdbcTdsPositionStore::row,
                companyCode, party, direction, code, taxYear);
        if (r.isEmpty()) throw new IllegalStateException("TDS position row vanished after insert: " + companyCode + "/" + party + "/" + code + "/" + taxYear);
        return r.get(0);
    }

    @Override
    public Optional<Row> find(String companyCode, String party, String direction, String code, String taxYear) {
        return jdbc.query(COLUMNS + " WHERE company_code = ? AND party = ? AND direction = ? AND tds_code = ? AND tax_year = ?", JdbcTdsPositionStore::row, companyCode, party, direction, code, taxYear).stream().findFirst();
    }

    @Override
    public boolean add(String companyCode, String party, String direction, String code, String taxYear, long baseDelta, long deductedDelta, long certDelta) {
        return jdbc.update("UPDATE fi.tds_position SET ytd_base_minor = ytd_base_minor + ?, ytd_deducted_minor = ytd_deducted_minor + ?, cert_base_minor = cert_base_minor + ?, "
                        + "version = version + 1, updated_at = now() WHERE company_code = ? AND party = ? AND direction = ? AND tds_code = ? AND tax_year = ?",
                baseDelta, deductedDelta, certDelta, companyCode, party, direction, code, taxYear) == 1;
    }

    @Override
    public List<Row> list(String companyCode, String taxYear, String party) {
        return jdbc.query(COLUMNS + " WHERE company_code = ? AND tax_year = ? AND (?::text IS NULL OR party = ?) ORDER BY party, direction, tds_code", JdbcTdsPositionStore::row, companyCode, taxYear, party, party);
    }
}
