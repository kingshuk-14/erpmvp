package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSubledgerStore implements SubledgerStore {
    private static final String ITEM_COLUMNS = "SELECT id, company_code, subledger, partner_id, entry_number, line_no, account_code, item_date, "
            + "currency, amount_txn, amount_local, residual_txn, residual_local, status, clearing_id FROM fi.open_item";

    private final JdbcTemplate jdbc;

    public JdbcSubledgerStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static OpenItem item(ResultSet rs, int n) throws SQLException {
        long cid = rs.getLong("clearing_id");
        boolean none = rs.wasNull();
        return new OpenItem(rs.getLong("id"), rs.getString("company_code"), rs.getString("subledger"), rs.getString("partner_id"),
                rs.getString("entry_number"), rs.getInt("line_no"), rs.getString("account_code").trim(),
                rs.getObject("item_date", LocalDate.class), rs.getString("currency").trim(), rs.getLong("amount_txn"),
                rs.getLong("amount_local"), rs.getLong("residual_txn"), rs.getLong("residual_local"), rs.getString("status"),
                none ? null : cid);
    }

    @Override
    public long insertOpenItem(OpenItem i) {
        Long id = jdbc.queryForObject("INSERT INTO fi.open_item (company_code, subledger, partner_id, entry_number, line_no, account_code, "
                        + "item_date, currency, amount_txn, amount_local, residual_txn, residual_local, status, clearing_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, i.companyCode(), i.subledger(), i.partnerId(), i.entryNumber(), i.lineNo(), i.accountCode(), i.itemDate(),
                i.currency(), i.amountTxn(), i.amountLocal(), i.residualTxn(), i.residualLocal(), i.status(), i.clearingId());
        return id == null ? 0L : id;
    }

    @Override
    public List<OpenItem> items(String company, String subledger, String partner, boolean onlyOpen) {
        return jdbc.query(ITEM_COLUMNS + " WHERE company_code = ? AND subledger = ? AND (?::text IS NULL OR partner_id = ?) "
                        + "AND (? = false OR status = 'OPEN') ORDER BY item_date, id",
                JdbcSubledgerStore::item, company, subledger, partner, partner, onlyOpen);
    }

    @Override
    public List<OpenItem> itemsOfEntry(String company, String entryNumber) {
        return jdbc.query(ITEM_COLUMNS + " WHERE company_code = ? AND entry_number = ? ORDER BY id", JdbcSubledgerStore::item, company, entryNumber);
    }

    @Override
    public List<OpenItem> lockItems(String company, List<Long> ids) {
        List<OpenItem> out = new ArrayList<>();
        for (Long id : ids) {
            out.addAll(jdbc.query(ITEM_COLUMNS + " WHERE company_code = ? AND id = ? FOR UPDATE", JdbcSubledgerStore::item, company, id));
        }
        return out;
    }

    @Override
    public long insertClearing(Clearing c) {
        Long id = jdbc.queryForObject("INSERT INTO fi.clearing (company_code, subledger, partner_id, kind, note, cleared_at, cleared_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, c.companyCode(), c.subledger(), c.partnerId(), c.kind(), c.note(),
                OffsetDateTime.ofInstant(c.at(), ZoneOffset.UTC), c.by());
        return id == null ? 0L : id;
    }

    @Override
    public void updateItem(long id, long residualTxn, long residualLocal, String status, Long clearingId) {
        jdbc.update("UPDATE fi.open_item SET residual_txn = ?, residual_local = ?, status = ?, clearing_id = ? WHERE id = ?",
                residualTxn, residualLocal, status, clearingId, id);
    }
}
