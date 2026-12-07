package com.alphaxine.alphavyne.platform.org.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrgStore implements OrgStore {
    static final String Q_LIST_COMPANY = "SELECT code, name, country, currency, active FROM org.company_code ORDER BY code";
    static final String Q_LIST_PLANT = "SELECT code, company_code, name, country, active FROM org.plant ORDER BY code";
    static final String Q_LIST_SLOC = "SELECT s.plant_code, s.code, s.name, s.active, p.company_code FROM org.storage_location s "
            + "JOIN org.plant p ON p.code = s.plant_code ORDER BY s.plant_code, s.code";
    static final String Q_LIST_CC = "SELECT code, company_code, name, active FROM org.cost_centre ORDER BY code";
    static final String Q_LIST_PC = "SELECT code, company_code, name, active FROM org.profit_centre ORDER BY code";
    static final String Q_INS_COMPANY = "INSERT INTO org.company_code (code, name, country, currency, active) VALUES (?, ?, ?, ?, ?)";
    static final String Q_INS_PLANT = "INSERT INTO org.plant (code, company_code, name, country, active) VALUES (?, ?, ?, ?, ?)";
    static final String Q_INS_SLOC = "INSERT INTO org.storage_location (plant_code, code, name, active) VALUES (?, ?, ?, ?)";
    static final String Q_INS_CC = "INSERT INTO org.cost_centre (code, company_code, name, active) VALUES (?, ?, ?, ?)";
    static final String Q_INS_PC = "INSERT INTO org.profit_centre (code, company_code, name, active) VALUES (?, ?, ?, ?)";
    static final String Q_UPD_COMPANY = "UPDATE org.company_code SET name = ?, country = ?, active = ?, version = version + 1 WHERE code = ?";
    static final String Q_UPD_PLANT = "UPDATE org.plant SET name = ?, country = ?, active = ?, version = version + 1 WHERE code = ?";
    static final String Q_UPD_SLOC = "UPDATE org.storage_location SET name = ?, active = ?, version = version + 1 WHERE plant_code = ? AND code = ?";
    static final String Q_UPD_CC = "UPDATE org.cost_centre SET name = ?, active = ?, version = version + 1 WHERE code = ?";
    static final String Q_UPD_PC = "UPDATE org.profit_centre SET name = ?, active = ?, version = version + 1 WHERE code = ?";
    static final String Q_KIDS_COMPANY = "SELECT (SELECT count(*) FROM org.plant WHERE company_code = ? AND active) "
            + "+ (SELECT count(*) FROM org.cost_centre WHERE company_code = ? AND active) "
            + "+ (SELECT count(*) FROM org.profit_centre WHERE company_code = ? AND active)";
    static final String Q_KIDS_PLANT = "SELECT count(*) FROM org.storage_location WHERE plant_code = ? AND active";

    private final JdbcTemplate jdbc;

    JdbcOrgStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static String t(ResultSet rs, String c) throws SQLException { String s = rs.getString(c); return s == null ? null : s.trim(); }

    @Override
    public List<OrgUnit> list(OrgUnitType type) {
        return switch (type) {
            case COMPANY_CODE -> jdbc.query(Q_LIST_COMPANY, (rs, n) -> new OrgUnit(type, t(rs, "code"), t(rs, "code"), rs.getString("name"),
                    null, t(rs, "code"), t(rs, "country"), t(rs, "currency"), rs.getBoolean("active")));
            case PLANT -> jdbc.query(Q_LIST_PLANT, (rs, n) -> new OrgUnit(type, t(rs, "code"), t(rs, "code"), rs.getString("name"),
                    t(rs, "company_code"), t(rs, "company_code"), t(rs, "country"), null, rs.getBoolean("active")));
            case STORAGE_LOCATION -> jdbc.query(Q_LIST_SLOC, (rs, n) -> new OrgUnit(type, t(rs, "plant_code") + ":" + t(rs, "code"), t(rs, "code"),
                    rs.getString("name"), t(rs, "plant_code"), t(rs, "company_code"), null, null, rs.getBoolean("active")));
            case COST_CENTRE -> jdbc.query(Q_LIST_CC, (rs, n) -> simple(type, rs));
            case PROFIT_CENTRE -> jdbc.query(Q_LIST_PC, (rs, n) -> simple(type, rs));
        };
    }

    private static OrgUnit simple(OrgUnitType type, ResultSet rs) throws SQLException {
        return new OrgUnit(type, t(rs, "code"), t(rs, "code"), rs.getString("name"), t(rs, "company_code"), t(rs, "company_code"),
                null, null, rs.getBoolean("active"));
    }

    @Override
    public Optional<OrgUnit> find(OrgUnitType type, String key) {
        return list(type).stream().filter(u -> u.key().equals(key)).findFirst();
    }

    @Override
    public void insert(OrgUnit u) {
        switch (u.type()) {
            case COMPANY_CODE -> jdbc.update(Q_INS_COMPANY, u.code(), u.name(), u.country(), u.currency(), u.active());
            case PLANT -> jdbc.update(Q_INS_PLANT, u.code(), u.parentCode(), u.name(), u.country(), u.active());
            case STORAGE_LOCATION -> jdbc.update(Q_INS_SLOC, u.parentCode(), u.code(), u.name(), u.active());
            case COST_CENTRE -> jdbc.update(Q_INS_CC, u.code(), u.parentCode(), u.name(), u.active());
            case PROFIT_CENTRE -> jdbc.update(Q_INS_PC, u.code(), u.parentCode(), u.name(), u.active());
        }
    }

    @Override
    public void update(OrgUnit u) {
        switch (u.type()) {
            case COMPANY_CODE -> jdbc.update(Q_UPD_COMPANY, u.name(), u.country(), u.active(), u.code());
            case PLANT -> jdbc.update(Q_UPD_PLANT, u.name(), u.country(), u.active(), u.code());
            case STORAGE_LOCATION -> jdbc.update(Q_UPD_SLOC, u.name(), u.active(), u.parentCode(), u.code());
            case COST_CENTRE -> jdbc.update(Q_UPD_CC, u.name(), u.active(), u.code());
            case PROFIT_CENTRE -> jdbc.update(Q_UPD_PC, u.name(), u.active(), u.code());
        }
    }

    @Override
    public boolean hasActiveChildren(OrgUnitType type, String key) {
        Long n = switch (type) {
            case COMPANY_CODE -> jdbc.queryForObject(Q_KIDS_COMPANY, Long.class, key, key, key);
            case PLANT -> jdbc.queryForObject(Q_KIDS_PLANT, Long.class, key);
            default -> 0L;
        };
        return n != null && n > 0;
    }
}
