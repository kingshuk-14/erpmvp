package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-032 copy and reference documents: the draft of a new journal that takes its lines from a posted entry (a copy), or with debit and credit swapped (a mirror image, what a manual reversal with a different date
 * would key). Read only: nothing is posted, no document is created; the draft goes to the journal screen, where the posting controls (period, accounts, dimensions, four eyes) apply as for any journal.
 * The posting date must be given and the source entry is named in the memo, so the new entry points back at it. Needs fi.journal.copy_enabled.
 */
@Service
public class JournalCopyService {
    private final LedgerStore store;
    private final ConfigApi config;

    public JournalCopyService(LedgerStore store, ConfigApi config) { this.store = store; this.config = config; }

    public Map<String, Object> draft(String company, String number, LocalDate date, boolean mirror) {
        if (!config.bool(FiW1.CFG_JOURNAL_COPY, company)) throw new PlatformException.Invalid("Copying a journal is switched off (" + FiW1.CFG_JOURNAL_COPY + ").");
        if (date == null) throw new PlatformException.Invalid("Give the posting date of the new journal.");
        JournalEntry e = store.findEntry(company, number == null ? "" : number.trim()).orElseThrow(() -> new PlatformException.NotFound("Journal entry " + number + " does not exist in company code " + company + "."));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (JournalLine l : e.lines()) {
            boolean foreign = l.currency() != null && !l.currency().isBlank() && !l.currency().equals(e.localCurrency());
            long dr = foreign ? l.txnDebit() : l.debit(), cr = foreign ? l.txnCredit() : l.credit();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("account", l.account());
            m.put("debit", mirror ? cr : dr); m.put("credit", mirror ? dr : cr);
            m.put("memo", l.memo());
            if (foreign) m.put("currency", l.currency());
            if (l.partner() != null) m.put("partner", l.partner());
            if (l.dims() != null) {
                if (l.dims().costCentre() != null) m.put("costCentre", l.dims().costCentre());
                if (l.dims().profitCentre() != null) m.put("profitCentre", l.dims().profitCentre());
                if (l.dims().segment() != null) m.put("segment", l.dims().segment());
                if (l.dims().project() != null) m.put("project", l.dims().project());
                if (l.dims().wbs() != null) m.put("wbs", l.dims().wbs());
            }
            lines.add(m);
        }
        return Data.mapOf("source", e.number(), "mode", mirror ? "MIRROR" : "COPY", "companyCode", company, "postingDate", date.toString(), "type", String.valueOf(e.type()),
                "narration", (mirror ? "Mirror of " : "Copy of ") + e.number() + (e.narration() == null || e.narration().isBlank() ? "" : ": " + e.narration()), "reference", e.reference(), "lines", lines,
                "note", "A draft only: key it in the journal screen. Nothing was posted, and the posting controls apply when it is.");
    }
}
