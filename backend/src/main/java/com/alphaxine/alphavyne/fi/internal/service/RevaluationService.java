package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import com.alphaxine.alphavyne.fi.internal.store.DeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.SubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Basic foreign-currency revaluation (unrealised exchange differences) of OPEN AP / AR items.
 *
 * Each open foreign-currency item is re-valued at the rate of the key date and compared with its carrying amount. The net
 * difference per sub-ledger is booked ONE-SIDED to a valuation-adjustment account (not to the reconciliation account, so the
 * sub-ledger keeps agreeing with the GL) against unrealised gain / loss, using account determination (event FX_REVALUATION).
 * The entry is automatically reversed on the next day when that day's period exists and is open, so the item values stay at
 * their original local amounts and the real difference is settled when the item is cleared (realised differences: not implemented).
 * One run per company and key date (the source register refuses a second one).
 */
@Service
public class RevaluationService {
    public record Row(String subledger, String partnerId, long itemId, String entryNumber, String currency, long residualTxn,
                      long carryingLocal, long revaluedLocal, long difference) {}

    public record Preview(String companyCode, LocalDate asOf, String localCurrency, List<Row> rows, long arDifference, long apDifference) {}

    public record Result(Preview preview, String entryNumber, String reversalNumber, String note) {}

    private final LedgerStore store;
    private final SubledgerStore items;
    private final DeterminationStore detStore;
    private final DeterminationService determination;
    private final LedgerService ledger;
    private final FxConverter fx;
    private final Clock clock;

    public RevaluationService(LedgerStore store, SubledgerStore items, DeterminationStore detStore, DeterminationService determination,
                              LedgerService ledger, FxConverter fx, Clock clock) {
        this.store = store;
        this.items = items;
        this.detStore = detStore;
        this.determination = determination;
        this.ledger = ledger;
        this.fx = fx;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Preview preview(String company, LocalDate asOf) {
        Company co = ledger.requireCompany(company);
        if (asOf == null) throw new LedgerException("Key date is required.");
        List<Row> rows = new ArrayList<>();
        long ar = 0, ap = 0;
        Map<String, BigDecimal> rateCache = new LinkedHashMap<>();
        for (String type : List.of("AR", "AP")) {
            for (OpenItem i : items.items(company, type, null, true)) {
                if (i.currency().equals(co.localCurrency()) || i.itemDate().isAfter(asOf)) continue;
                BigDecimal rate = rateCache.computeIfAbsent(i.currency(), c -> fx.rate(c, co.localCurrency(), asOf));
                long abs = fx.convert(Math.abs(i.residualTxn()), i.currency(), co.localCurrency(), rate);
                long revalued = i.residualTxn() < 0 ? -abs : abs;
                long diff = revalued - i.residualLocal();
                rows.add(new Row(type, i.partnerId(), i.id(), i.entryNumber(), i.currency(), i.residualTxn(), i.residualLocal(), revalued, diff));
                if (type.equals("AR")) ar += diff; else ap += diff;
            }
        }
        return new Preview(company, asOf, co.localCurrency(), List.copyOf(rows), ar, ap);
    }

    @Transactional
    public Result run(String company, LocalDate asOf, String user) {
        Company co = ledger.requireCompany(company);
        Preview p = preview(company, asOf);
        if (p.arDifference() == 0 && p.apDifference() == 0) {
            throw new LedgerException("Nothing to revalue: no open foreign-currency item changes in value at " + asOf + ".");
        }
        Map<String, Account> accounts = new LinkedHashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        Set<String> assigned = store.assignedAccounts(company);

        List<Draft.DraftLine> lines = new ArrayList<>();
        // Receivables (debit-normal): a rise in value is a gain.
        add(lines, p.arDifference() > 0, Math.abs(p.arDifference()), "FX_REVAL_ADJ_AR", co, accounts, assigned);
        // Payables (credit-normal): a rise in the amount owed is a loss.
        add(lines, p.apDifference() < 0, Math.abs(p.apDifference()), "FX_REVAL_ADJ_AP", co, accounts, assigned);
        String actor = user == null ? "system" : user;
        PostingRef existing = detStore.postingRef(company, "fi", "FX_REVALUATION", asOf.toString(), "FX_REVALUATION").orElse(null);
        if (existing != null) throw new PlatformException.Conflict("Revaluation as of " + asOf + " was already posted as " + existing.entryNumber() + ".");

        JournalEntry e = ledger.postFromModule(new Draft(company, asOf, EntryType.ADJUSTING, EntryScope.ALL,
                "Unrealised FX revaluation of open items as of " + asOf, "FXREVAL-" + asOf, lines, null), actor);
        detStore.insertPostingRef(new PostingRef(company, "fi", "FX_REVALUATION", asOf.toString(), "FX_REVALUATION", e.number(), actor,
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), "AR " + p.arDifference() + ", AP " + p.apDifference()));

        String reversal = null;
        String note = "Reversal not posted: the next day's period does not exist or is closed; reverse " + e.number() + " manually when it opens.";
        LocalDate next = asOf.plusDays(1);
        FiscalPeriod np = store.periods(company).stream().filter(x -> x.id().equals(FiscalCalendar.periodIdOf(next))).findFirst().orElse(null);
        if (np != null && np.status() == PeriodStatus.OPEN) {
            reversal = ledger.reverse(company, e.number(), next, "Automatic reversal of FX revaluation as of " + asOf, actor).number();
            note = "Reversed automatically on " + next + ".";
        }
        return new Result(p, e.number(), reversal, note);
    }

    /** Debit/credit pair of one revaluation result. Gain: adjustment account Dr / gain Cr; loss: loss Dr / adjustment Cr (both sub-ledgers). */
    private void add(List<Draft.DraftLine> lines, boolean gain, long amount, String adjKey, Company co, Map<String, Account> accounts,
                     Set<String> assigned) {
        if (amount == 0) return;
        String adj = determination.resolve("FX_REVALUATION", adjKey, co.code(), Map.of(), accounts, assigned).account().code();
        String pl = determination.resolve("FX_REVALUATION", gain ? "FX_UNREALISED_GAIN" : "FX_UNREALISED_LOSS", co.code(), Map.of(), accounts, assigned)
                .account().code();
        String memo = "FX revaluation";
        if (gain) {
            lines.add(new Draft.DraftLine(adj, amount, null, memo));
            lines.add(new Draft.DraftLine(pl, null, amount, memo));
        } else {
            lines.add(new Draft.DraftLine(pl, amount, null, memo));
            lines.add(new Draft.DraftLine(adj, null, amount, memo));
        }
    }
}
