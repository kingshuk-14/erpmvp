package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Currency;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.ExchangeRate;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Uom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMasterDataStore implements MasterDataStore {
    static final String Q_CURRENCIES = "SELECT code, name, minor_units, active FROM masterdata.currency ORDER BY code";
    static final String Q_CURRENCY = "SELECT code, name, minor_units, active FROM masterdata.currency WHERE code = ?";
    static final String Q_INS_CURRENCY = "INSERT INTO masterdata.currency (code, name, minor_units, active) VALUES (?, ?, ?, ?)";
    static final String Q_UOMS = "SELECT code, name, dimension, active FROM masterdata.uom ORDER BY code";
    static final String Q_UOM = "SELECT code, name, dimension, active FROM masterdata.uom WHERE code = ?";
    static final String Q_INS_UOM = "INSERT INTO masterdata.uom (code, name, dimension, active) VALUES (?, ?, ?, ?)";
    static final String BP_COLS = "number, kind, name, tax_id, country, email, phone, city, address, active, created_at, created_by, "
            + "updated_at, updated_by, version";
    static final String Q_SEARCH_BP = "SELECT " + BP_COLS + " FROM masterdata.business_partner b WHERE "
            + "(?::text IS NULL OR lower(name) LIKE '%' || lower(?) || '%' OR number LIKE upper(?) || '%') "
            + "AND (?::text IS NULL OR EXISTS (SELECT 1 FROM masterdata.business_partner_role r WHERE r.bp_number = b.number AND r.role = ?)) "
            + "ORDER BY active DESC, number LIMIT ?";
    static final String Q_BP = "SELECT " + BP_COLS + " FROM masterdata.business_partner WHERE number = ?";
    static final String Q_BP_ROLES = "SELECT bp_number, role FROM masterdata.business_partner_role";
    static final String Q_BP_ROLES_ONE = "SELECT role FROM masterdata.business_partner_role WHERE bp_number = ?";
    static final String Q_INS_BP = "INSERT INTO masterdata.business_partner (number, kind, name, tax_id, country, email, phone, city, "
            + "address, active, created_at, created_by, updated_at, updated_by, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
    static final String Q_UPD_BP = "UPDATE masterdata.business_partner SET name = ?, tax_id = ?, country = ?, email = ?, phone = ?, "
            + "city = ?, address = ?, active = ?, updated_at = ?, updated_by = ?, version = version + 1 WHERE number = ? AND version = ?";
    static final String Q_DEL_BP_ROLES = "DELETE FROM masterdata.business_partner_role WHERE bp_number = ?";
    static final String Q_INS_BP_ROLE = "INSERT INTO masterdata.business_partner_role (bp_number, role) VALUES (?, ?)";
    static final String MAT_COLS = "number, description, material_type, base_uom, active, created_at, created_by, updated_at, updated_by, version";
    static final String Q_MATERIALS = "SELECT " + MAT_COLS + " FROM masterdata.material WHERE "
            + "(?::text IS NULL OR lower(description) LIKE '%' || lower(?) || '%' OR number LIKE upper(?) || '%') ORDER BY number LIMIT ?";
    static final String Q_MATERIAL = "SELECT " + MAT_COLS + " FROM masterdata.material WHERE number = ?";
    static final String Q_INS_MATERIAL = "INSERT INTO masterdata.material (number, description, material_type, base_uom, active, created_at, "
            + "created_by, updated_at, updated_by, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
    static final String Q_UPD_MATERIAL = "UPDATE masterdata.material SET description = ?, active = ?, updated_at = ?, updated_by = ?, "
            + "version = version + 1 WHERE number = ? AND version = ?";

    static final String RATE_COLS = "from_currency, to_currency, rate_type, valid_from, rate, created_at, created_by";
    static final String Q_RATES = "SELECT " + RATE_COLS + " FROM masterdata.exchange_rate WHERE (?::text IS NULL OR from_currency = ?) "
            + "AND (?::text IS NULL OR to_currency = ?) AND (?::text IS NULL OR rate_type = ?) ORDER BY valid_from DESC, from_currency, to_currency LIMIT ?";
    static final String Q_RATE_ON = "SELECT " + RATE_COLS + " FROM masterdata.exchange_rate WHERE from_currency = ? AND to_currency = ? "
            + "AND rate_type = ? AND valid_from <= ? ORDER BY valid_from DESC LIMIT 1";
    static final String Q_INS_RATE = "INSERT INTO masterdata.exchange_rate (" + RATE_COLS + ") VALUES (?, ?, ?, ?, ?, ?, ?) "
            + "ON CONFLICT DO NOTHING";

    private final JdbcTemplate jdbc;

    JdbcMasterDataStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public List<Currency> currencies() { return jdbc.query(Q_CURRENCIES, JdbcMasterDataStore::currency); }
    @Override public Optional<Currency> currency(String code) { return jdbc.query(Q_CURRENCY, JdbcMasterDataStore::currency, code).stream().findFirst(); }
    @Override public void insertCurrency(Currency c) { jdbc.update(Q_INS_CURRENCY, c.code(), c.name(), c.minorUnits(), c.active()); }
    private static Currency currency(ResultSet rs, int n) throws SQLException {
        return new Currency(rs.getString("code").trim(), rs.getString("name"), rs.getInt("minor_units"), rs.getBoolean("active"));
    }

    @Override public List<Uom> uoms() { return jdbc.query(Q_UOMS, JdbcMasterDataStore::uom); }
    @Override public Optional<Uom> uom(String code) { return jdbc.query(Q_UOM, JdbcMasterDataStore::uom, code).stream().findFirst(); }
    @Override public void insertUom(Uom u) { jdbc.update(Q_INS_UOM, u.code(), u.name(), u.dimension(), u.active()); }
    private static Uom uom(ResultSet rs, int n) throws SQLException {
        return new Uom(rs.getString("code"), rs.getString("name"), rs.getString("dimension"), rs.getBoolean("active"));
    }

    private static BusinessPartner partner(ResultSet rs, Set<String> roles) throws SQLException {
        String c = rs.getString("country");
        return new BusinessPartner(rs.getString("number"), rs.getString("kind"), rs.getString("name"), rs.getString("tax_id"),
                c == null ? null : c.trim(), rs.getString("email"), rs.getString("phone"), rs.getString("city"), rs.getString("address"),
                rs.getBoolean("active"), roles, rs.getTimestamp("created_at").toInstant(), rs.getString("created_by"),
                rs.getTimestamp("updated_at").toInstant(), rs.getString("updated_by"), rs.getInt("version"));
    }

    @Override public List<BusinessPartner> searchPartners(String query, String role, int limit) {
        String q = query == null || query.isBlank() ? null : query.trim();
        String r = role == null || role.isBlank() ? null : role;
        Map<String, Set<String>> roles = allRoles();
        return jdbc.query(Q_SEARCH_BP, (rs, n) -> partner(rs, roles.getOrDefault(rs.getString("number"), Set.of())),
                q, q, q, r, r, limit);
    }

    private Map<String, Set<String>> allRoles() {
        Map<String, Set<String>> out = new java.util.HashMap<>();
        jdbc.query(Q_BP_ROLES, rs -> { out.computeIfAbsent(rs.getString(1), k -> new LinkedHashSet<>()).add(rs.getString(2)); });
        return out;
    }

    @Override public Optional<BusinessPartner> partner(String number) {
        Set<String> roles = new LinkedHashSet<>(jdbc.query(Q_BP_ROLES_ONE, (rs, n) -> rs.getString(1), number));
        return jdbc.query(Q_BP, (rs, n) -> partner(rs, roles), number).stream().findFirst();
    }

    @Override public void insertPartner(BusinessPartner p) {
        jdbc.update(Q_INS_BP, p.number(), p.kind(), p.name(), p.taxId(), p.country(), p.email(), p.phone(), p.city(), p.address(),
                p.active(), Timestamp.from(p.createdAt()), p.createdBy(), Timestamp.from(p.updatedAt()), p.updatedBy());
        for (String r : p.roles()) jdbc.update(Q_INS_BP_ROLE, p.number(), r);
    }

    @Override public boolean updatePartner(BusinessPartner p) {
        int n = jdbc.update(Q_UPD_BP, p.name(), p.taxId(), p.country(), p.email(), p.phone(), p.city(), p.address(), p.active(),
                Timestamp.from(p.updatedAt()), p.updatedBy(), p.number(), p.version());
        if (n != 1) return false;
        jdbc.update(Q_DEL_BP_ROLES, p.number());
        for (String r : p.roles()) jdbc.update(Q_INS_BP_ROLE, p.number(), r);
        return true;
    }

    private static Material material(ResultSet rs, int n) throws SQLException {
        return new Material(rs.getString("number"), rs.getString("description"), rs.getString("material_type"), rs.getString("base_uom"),
                rs.getBoolean("active"), rs.getTimestamp("created_at").toInstant(), rs.getString("created_by"),
                rs.getTimestamp("updated_at").toInstant(), rs.getString("updated_by"), rs.getInt("version"));
    }

    @Override public List<Material> materials(String query, int limit) {
        String q = query == null || query.isBlank() ? null : query.trim();
        return jdbc.query(Q_MATERIALS, JdbcMasterDataStore::material, q, q, q, limit);
    }
    @Override public Optional<Material> material(String number) { return jdbc.query(Q_MATERIAL, JdbcMasterDataStore::material, number).stream().findFirst(); }
    @Override public void insertMaterial(Material m) {
        jdbc.update(Q_INS_MATERIAL, m.number(), m.description(), m.materialType(), m.baseUom(), m.active(), Timestamp.from(m.createdAt()),
                m.createdBy(), Timestamp.from(m.updatedAt()), m.updatedBy());
    }
    @Override public boolean updateMaterial(Material m) {
        return jdbc.update(Q_UPD_MATERIAL, m.description(), m.active(), Timestamp.from(m.updatedAt()), m.updatedBy(), m.number(), m.version()) == 1;
    }


    private static ExchangeRate rate(ResultSet rs, int n) throws SQLException {
        return new ExchangeRate(rs.getString("from_currency").trim(), rs.getString("to_currency").trim(), rs.getString("rate_type"),
                rs.getObject("valid_from", LocalDate.class), rs.getBigDecimal("rate"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("created_by"));
    }

    @Override public List<ExchangeRate> rates(String from, String to, String rateType, int limit) {
        return jdbc.query(Q_RATES, JdbcMasterDataStore::rate, from, from, to, to, rateType, rateType, limit);
    }
    @Override public Optional<ExchangeRate> rateOn(String from, String to, String rateType, LocalDate on) {
        return jdbc.query(Q_RATE_ON, JdbcMasterDataStore::rate, from, to, rateType, on).stream().findFirst();
    }
    @Override public boolean insertRate(ExchangeRate r) {
        return jdbc.update(Q_INS_RATE, r.fromCurrency(), r.toCurrency(), r.rateType(), r.validFrom(), r.rate(),
                Timestamp.from(r.createdAt()), r.createdBy()) == 1;
    }
}
