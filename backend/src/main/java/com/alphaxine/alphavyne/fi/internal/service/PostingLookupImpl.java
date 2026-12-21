package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.PostingLookup;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import com.alphaxine.alphavyne.fi.internal.store.DeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only {@link PostingLookup}: source-document register, journal and account types. No write path (WP-14). */
@Service
public class PostingLookupImpl implements PostingLookup {
    private final DeterminationStore refs;
    private final LedgerStore ledger;

    public PostingLookupImpl(DeterminationStore refs, LedgerStore ledger) {
        this.refs = refs;
        this.ledger = ledger;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Posted> posted(String companyCode, Collection<Source> sources) {
        Map<String, Posted> out = new LinkedHashMap<>();
        if (sources == null || sources.isEmpty()) return out;
        Set<String> expense = ledger.accounts().stream().filter(a -> a.type() == AccountType.EXPENSE).map(Account::code).collect(Collectors.toSet());
        Map<String, String> reversals = null;
        Map<String, JournalEntry> cache = new HashMap<>();
        for (Source s : sources) {
            PostingRef ref = refs.postingRef(companyCode, s.module(), s.type(), s.id(), s.event()).orElse(null);
            if (ref == null) continue;
            if (reversals == null) reversals = ledger.reversals(companyCode);
            JournalEntry e = cache.computeIfAbsent(ref.entryNumber(), n -> ledger.findEntry(companyCode, n).orElse(null));
            if (e == null) continue;
            boolean reversed = reversals.containsKey(e.number());
            long net = 0;
            for (JournalLine l : e.lines()) if (expense.contains(l.account())) net += l.debit() - l.credit();
            out.put(s.key(), new Posted(e.number(), e.date(), s.event(), reversed ? 0 : net, reversed));
        }
        return out;
    }
}
