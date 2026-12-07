package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDeterminationStore implements DeterminationStore {
    private static final String RULE_COLUMNS = "SELECT id, event_code, account_key, company_code, material_group, plant, partner_group, "
            + "tax_code, account_code, description, active, created_at, created_by FROM fi.determination_rule";
    private static final String REF_COLUMNS = "SELECT company_code, source_module, source_type, source_id, business_event, entry_number, "
            + "posted_by, posted_at, trace FROM fi.posting_ref";

    private final JdbcTemplate jdbc;

    public JdbcDeterminationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public List<PostingEvent> events() {
        Map<String, List<PostingEvent.EventLine>> lines = new LinkedHashMap<>();
        jdbc.query("SELECT event_code, line_no, side, account_key, component, subledger, optional FROM fi.posting_event_line "
                + "ORDER BY event_code, line_no", rs -> {
            lines.computeIfAbsent(rs.getString("event_code"), k -> new ArrayList<>()).add(new PostingEvent.EventLine(
                    rs.getInt("line_no"), rs.getString("side").trim(), rs.getString("account_key"), rs.getString("component"),
                    rs.getString("subledger"), rs.getBoolean("optional")));
        });
        return jdbc.query("SELECT code, description, active FROM fi.posting_event ORDER BY code",
                (rs, n) -> new PostingEvent(rs.getString("code"), rs.getString("description"), rs.getBoolean("active"),
                        List.copyOf(lines.getOrDefault(rs.getString("code"), List.of()))));
    }

    @Override
    public Optional<PostingEvent> event(String code) {
        return events().stream().filter(e -> e.code().equals(code)).findFirst();
    }

    private static DeterminationRule rule(ResultSet rs, int n) throws SQLException {
        return new DeterminationRule(rs.getLong("id"), rs.getString("event_code"), rs.getString("account_key"), rs.getString("company_code"),
                rs.getString("material_group"), rs.getString("plant"), rs.getString("partner_group"), rs.getString("tax_code"),
                rs.getString("account_code").trim(), rs.getString("description"), rs.getBoolean("active"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("created_by"));
    }

    @Override
    public List<DeterminationRule> rules(String eventCode) {
        return jdbc.query(RULE_COLUMNS + " WHERE (?::text IS NULL OR event_code = ?) ORDER BY event_code, account_key, id",
                JdbcDeterminationStore::rule, eventCode, eventCode);
    }

    @Override
    public Optional<DeterminationRule> rule(long id) {
        return jdbc.query(RULE_COLUMNS + " WHERE id = ?", JdbcDeterminationStore::rule, id).stream().findFirst();
    }

    @Override
    public long insertRule(DeterminationRule r) {
        Long id = jdbc.queryForObject("INSERT INTO fi.determination_rule (event_code, account_key, company_code, material_group, plant, "
                        + "partner_group, tax_code, account_code, description, active, created_at, created_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, r.eventCode(), r.accountKey(), r.companyCode(), r.materialGroup(), r.plant(), r.partnerGroup(), r.taxCode(),
                r.accountCode(), r.description(), r.active(), OffsetDateTime.ofInstant(r.createdAt(), ZoneOffset.UTC), r.createdBy());
        return id == null ? 0L : id;
    }

    @Override
    public void updateRule(long id, String accountCode, String description, boolean active) {
        jdbc.update("UPDATE fi.determination_rule SET account_code = ?, description = ?, active = ? WHERE id = ?",
                accountCode, description, active, id);
    }

    @Override
    public boolean ruleKeyExists(DeterminationRule r) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM fi.determination_rule WHERE event_code = ? AND account_key = ? AND company_code = ? "
                        + "AND material_group = ? AND plant = ? AND partner_group = ? AND tax_code = ?",
                Long.class, r.eventCode(), r.accountKey(), r.companyCode(), r.materialGroup(), r.plant(), r.partnerGroup(), r.taxCode());
        return n != null && n > 0;
    }

    @Override
    public boolean insertPostingRef(PostingRef r) {
        return jdbc.update("INSERT INTO fi.posting_ref (company_code, source_module, source_type, source_id, business_event, entry_number, "
                        + "posted_by, posted_at, trace) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                r.companyCode(), r.sourceModule(), r.sourceType(), r.sourceId(), r.businessEvent(), r.entryNumber(), r.postedBy(),
                OffsetDateTime.ofInstant(r.postedAt(), ZoneOffset.UTC), r.trace()) == 1;
    }

    private static PostingRef ref(ResultSet rs, int n) throws SQLException {
        return new PostingRef(rs.getString("company_code"), rs.getString("source_module"), rs.getString("source_type"),
                rs.getString("source_id"), rs.getString("business_event"), rs.getString("entry_number"), rs.getString("posted_by"),
                rs.getObject("posted_at", OffsetDateTime.class).toInstant(), rs.getString("trace"));
    }

    @Override
    public Optional<PostingRef> postingRef(String company, String sourceModule, String sourceType, String sourceId, String event) {
        return jdbc.query(REF_COLUMNS + " WHERE company_code = ? AND source_module = ? AND source_type = ? AND source_id = ? AND business_event = ?",
                JdbcDeterminationStore::ref, company, sourceModule, sourceType, sourceId, event).stream().findFirst();
    }

    @Override
    public Optional<PostingRef> postingRefOfEntry(String company, String entryNumber) {
        return jdbc.query(REF_COLUMNS + " WHERE company_code = ? AND entry_number = ?", JdbcDeterminationStore::ref, company, entryNumber)
                .stream().findFirst();
    }
}
