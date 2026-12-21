package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Reversal with reason codes (FI-027) and mass reversal (FI-028). Both are additions in front of {@link LedgerService#reverse}, which stays the only place a reversal is posted:
 * with {@code fi.reversal.reason_codes.enabled} off the call is exactly the old one (free-text reason, any date); with it on a code of an active REVERSAL_REASON is required and its date
 * rule applies. Mass reversal ({@code fi.reversal.mass.enabled}) reverses entry by entry, each in its own transaction, and reports every entry: a refused one never stops the others.
 */
@Service
public class ReversalService {
    private final LedgerService ledger;
    private final LedgerStore store;
    private final ConfigApi config;
    private final RecordStores stores;
    private final Clock clock;

    public ReversalService(LedgerService ledger, LedgerStore store, ConfigApi config, RecordStores stores, Clock clock) {
        this.ledger = ledger; this.store = store; this.config = config; this.stores = stores; this.clock = clock;
    }

    /** One entry. Throws {@link LedgerException} with the reason it was refused. */
    public JournalEntry reverse(String company, String number, LocalDate date, String reasonCode, String reason, String user) {
        String text = prepare(company, number, date, reasonCode, reason);
        return ledger.reverse(company, number, date, text, user);
    }

    private String prepare(String company, String number, LocalDate date, String reasonCode, String reason) {
        if (!config.bool(FiB1.CFG_REVERSAL_REASONS, company)) return reason;
        if (reasonCode == null || reasonCode.isBlank()) throw new LedgerException("A reversal reason code is required.");
        Doc r = stores.of("fi").find("ref." + FiB1.REVERSAL_REASON, reasonCode.trim()).orElse(null);
        if (r == null || !"ACTIVE".equals(r.status())) throw new LedgerException("Reversal reason " + reasonCode + " does not exist or is not active.");
        String rule = Data.str(r.data(), "dateRule");
        JournalEntry orig = store.findEntry(company, number).orElse(null);
        if ("ORIGINAL".equals(rule) && orig != null && date != null && !date.equals(orig.date())) throw new LedgerException("Reason " + reasonCode + " reverses on the posting date of the original (" + orig.date() + ").");
        if ("TODAY".equals(rule) && date != null && !date.equals(LocalDate.now(clock))) throw new LedgerException("Reason " + reasonCode + " reverses on the current date (" + LocalDate.now(clock) + ").");
        String name = Data.str(r.data(), "name");
        return reasonCode.trim() + (name == null ? "" : " " + name) + (reason == null || reason.isBlank() ? "" : ": " + reason.trim());
    }

    /** What to reverse: explicit entry numbers, or a selection (filters). */
    public record MassRequest(String company, List<String> numbers, LocalDate from, LocalDate to, String referenceContains, LocalDate date, String reasonCode, String reason, boolean dryRun) {}

    public record Row(String number, String status, String reversal, String message) {}

    public record MassResult(boolean dryRun, int selected, int reversed, int skipped, List<Row> rows) {}

    public MassResult mass(MassRequest q, String user) {
        String co = q.company();
        if (!config.bool(FiB1.CFG_REVERSAL_MASS, co)) throw new LedgerException("Mass reversal is not switched on (fi.reversal.mass.enabled).");
        long cap = config.number(FiB1.CFG_REVERSAL_MASS_MAX, co);
        if (cap <= 0) cap = 100;
        LinkedHashSet<String> numbers = new LinkedHashSet<>();
        if (q.numbers() != null) for (String n : q.numbers()) if (n != null && !n.isBlank()) numbers.add(n.trim());
        if (numbers.isEmpty()) {
            if (q.from() == null && q.to() == null && (q.referenceContains() == null || q.referenceContains().isBlank())) throw new LedgerException("Name the entries to reverse, or a date range or reference to select them.");
            String refPart = q.referenceContains() == null ? null : q.referenceContains().trim().toLowerCase();
            var reversed = store.reversals(co);
            for (JournalEntry e : store.entries(co).stream().sorted(Comparator.comparingLong(JournalEntry::seq)).toList()) {
                if (e.type() == EntryType.REVERSAL || e.type() == EntryType.CLOSING || reversed.containsKey(e.number())) continue;
                if (q.from() != null && e.date().isBefore(q.from())) continue;
                if (q.to() != null && e.date().isAfter(q.to())) continue;
                if (refPart != null && !refPart.isEmpty() && !(e.reference() != null && e.reference().toLowerCase().contains(refPart))) continue;
                numbers.add(e.number());
            }
        }
        if (numbers.size() > cap) throw new LedgerException("The selection has " + numbers.size() + " entries; one request reverses at most " + cap + " (fi.reversal.mass.max_entries).");
        boolean reasonMissing = q.reason() == null || q.reason().isBlank();
        List<Row> rows = new ArrayList<>();
        int done = 0, skipped = 0;
        for (String n : numbers) {
            try {
                String blocker = ledger.reversalBlocker(co, n, reasonMissing && !config.bool(FiB1.CFG_REVERSAL_REASONS, co));
                if (blocker != null) throw new LedgerException(blocker);
                prepare(co, n, q.date(), q.reasonCode(), q.reason());   // reason code and date rule, before anything is written
                if (q.dryRun()) { rows.add(new Row(n, "WOULD_REVERSE", null, null)); done++; continue; }
                JournalEntry rev = reverse(co, n, q.date(), q.reasonCode(), q.reason(), user);
                rows.add(new Row(n, "REVERSED", rev.number(), null)); done++;
            } catch (LedgerException e) {
                rows.add(new Row(n, "SKIPPED", null, e.getMessage())); skipped++;
            }
        }
        return new MassResult(q.dryRun(), numbers.size(), done, skipped, rows);
    }
}
