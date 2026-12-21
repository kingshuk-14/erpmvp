package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.platform.common.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMigrationReconStore implements MigrationReconStore {
    static final String COLS = "id, company_code, cut_over_date, status, differences, report::text AS report, report_hash, created_by, created_at, signed_by, signed_at, sign_note";
    static final String Q_INS = "INSERT INTO fi.migration_recon (company_code, cut_over_date, status, differences, report, report_hash, created_by, created_at) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?) RETURNING id";
    static final String Q_FIND = "SELECT " + COLS + " FROM fi.migration_recon WHERE id = ?";
    static final String Q_LIST = "SELECT " + COLS + " FROM fi.migration_recon WHERE (?::text IS NULL OR company_code = ?) ORDER BY id DESC LIMIT ?";
    static final String Q_CURRENT = "SELECT " + COLS + " FROM fi.migration_recon WHERE company_code = ? AND status = 'SIGNED_OFF'";
    static final String Q_SUPERSEDE = "UPDATE fi.migration_recon SET status = 'SUPERSEDED' WHERE company_code = (SELECT company_code FROM fi.migration_recon WHERE id = ?) AND status = 'SIGNED_OFF' AND id <> ?";
    static final String Q_SIGN = "UPDATE fi.migration_recon SET status = 'SIGNED_OFF', signed_by = ?, signed_at = ?, sign_note = ? WHERE id = ? AND status = 'OPEN'";

    static final String Q_SECOND = "SELECT second_signed_by, second_signed_at, second_sign_note FROM fi.migration_recon WHERE id = ? AND second_signed_by IS NOT NULL";
    static final String Q_SECOND_SIGN = "UPDATE fi.migration_recon SET second_signed_by = ?, second_signed_at = ?, second_sign_note = ? WHERE id = ? AND status = 'SIGNED_OFF' AND second_signed_by IS NULL";

    private final JdbcTemplate jdbc;

    public JdbcMigrationReconStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Instant inst(Timestamp t) { return t == null ? null : t.toInstant(); }

    private static Run run(ResultSet rs, int n) throws SQLException {
        return new Run(rs.getLong("id"), rs.getString("company_code"), rs.getObject("cut_over_date", LocalDate.class), rs.getString("status"), rs.getInt("differences"),
                Json.parseObject(rs.getString("report")), rs.getString("report_hash"), rs.getString("created_by"), inst(rs.getTimestamp("created_at")), rs.getString("signed_by"),
                inst(rs.getTimestamp("signed_at")), rs.getString("sign_note"));
    }

    @Override
    public long insert(Run r) {
        Long id = jdbc.queryForObject(Q_INS, Long.class, r.companyCode(), r.cutOverDate(), r.status(), r.differences(), Json.write(r.report()), r.reportHash(), r.createdBy(), Timestamp.from(r.createdAt()));
        return id == null ? 0L : id;
    }

    @Override public Optional<Run> find(long id) { return jdbc.query(Q_FIND, JdbcMigrationReconStore::run, id).stream().findFirst(); }

    @Override public List<Run> list(String companyCode, int limit) { return jdbc.query(Q_LIST, JdbcMigrationReconStore::run, companyCode, companyCode, limit); }

    @Override public Optional<Run> currentSignOff(String companyCode) { return jdbc.query(Q_CURRENT, JdbcMigrationReconStore::run, companyCode).stream().findFirst(); }

    @Override
    public boolean sign(long id, String by, Instant at, String note) {
        if (find(id).filter(r -> OPEN.equals(r.status())).isEmpty()) return false;
        jdbc.update(Q_SUPERSEDE, id, id);
        return jdbc.update(Q_SIGN, by, Timestamp.from(at), note, id) == 1;
    }

    @Override public Optional<Second> second(long id) {
        return jdbc.query(Q_SECOND, (rs, n) -> new Second(rs.getString("second_signed_by"), inst(rs.getTimestamp("second_signed_at")), rs.getString("second_sign_note")), id).stream().findFirst();
    }

    @Override public boolean secondSign(long id, String by, Instant at, String note) { return jdbc.update(Q_SECOND_SIGN, by, Timestamp.from(at), note, id) == 1; }
}
