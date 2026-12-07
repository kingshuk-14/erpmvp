package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BankConnector;
import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Basic treasury (FI-011): the cash position of a company (book balance of the configured cash accounts, with the bank's own balance where an adapter can report it) and a
 * weekly cash forecast from open customer items (expected inflows at item date plus the configured receivable terms) and open vendor items (outflows at item date plus the
 * payable terms). Overdue items fall into the first week; unapplied payments and credit memos (negative items) are already in the bank balance and are not forecast. All amounts are in the company currency (open items at their local value); a warning is raised when a week closes
 * below the account's minimum balance. Read-only: it posts nothing and moves no money.
 */
@Service
public class TreasuryService {
    private final RecordStores stores;
    private final LedgerStore ledger;
    private final SubledgerService subledger;
    private final ConfigApi config;
    private final List<BankConnector> banks;

    public TreasuryService(RecordStores stores, LedgerStore ledger, SubledgerService subledger, ConfigApi config, List<BankConnector> banks) {
        this.stores = stores;
        this.ledger = ledger;
        this.subledger = subledger;
        this.config = config;
        this.banks = banks;
    }

    private long terms(String key, String company) { long n = config.number(key, company); return n > 0 ? n : 30; }

    public Map<String, Object> position(String company, LocalDate asOf, int weeks) {
        Company co = ledger.company(company).orElseThrow(() -> new PlatformException.NotFound("Company code " + company + " is not set up in Finance."));
        if (weeks < 1 || weeks > 26) throw new PlatformException.Invalid("The forecast covers 1 to 26 weeks.");
        List<Doc> accounts = new ArrayList<>();
        for (Doc a : stores.of("fi").list(RecordStore.Query.of("ref." + FiExt.TREASURY_ACCOUNT).status("ACTIVE").limit(1000))) if (company.equals(Data.str(a.data(), "companyCode"))) accounts.add(a);
        var balances = ledger.balances(company, Ledger.IND_AS, null, asOf);
        long cash = 0, minimum = 0;
        List<Object> rows = new ArrayList<>();
        Optional<BankConnector> bank = banks.stream().filter(BankConnector::live).findFirst();
        for (Doc a : accounts) {
            var b = balances.get(a.number());
            long book = b == null ? 0 : b.debit() - b.credit();
            cash += book;
            minimum += Data.lng(a.data(), "minBalance");
            Optional<BankConnector.BankBalance> bb = bank.flatMap(c -> c.balance(company, a.number(), asOf));
            rows.add(Data.mapOf("account", a.number(), "name", Data.str(a.data(), "name"), "bookBalance", book, "bankBalance", bb.map(BankConnector.BankBalance::balance).orElse(null), "difference", bb.map(x -> x.balance() - book).orElse(null)));
        }
        long[] in = new long[weeks], out = new long[weeks];
        long arTerms = terms(FiConfigKeys.AR_TERMS_DAYS, company), apTerms = terms(FiConfigKeys.PAYMENT_TERMS_DAYS, company);
        for (OpenItem i : subledger.openItems(company, "AR", null, true)) bucket(in, asOf, i.itemDate().plusDays(arTerms), i.residualLocal());
        for (OpenItem i : subledger.openItems(company, "AP", null, true)) bucket(out, asOf, i.itemDate().plusDays(apTerms), i.residualLocal());   // payables are outflows
        List<Object> forecast = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        long running = cash;
        for (int w = 0; w < weeks; w++) {
            running += in[w] - out[w];
            boolean below = !accounts.isEmpty() && running < minimum;
            if (below) warnings.add("Week " + (w + 1) + " (to " + asOf.plusDays(7L * (w + 1)) + ") closes at " + running + " below the minimum " + minimum + ".");
            forecast.add(Data.mapOf("week", w + 1, "from", asOf.plusDays(7L * w).toString(), "to", asOf.plusDays(7L * (w + 1)).toString(), "inflow", in[w], "outflow", out[w], "closing", running, "belowMinimum", below));
        }
        return Data.mapOf("company", company, "currency", co.localCurrency(), "asOf", asOf.toString(), "cashPosition", cash, "minimumBalance", minimum, "accounts", rows, "forecast", forecast, "warnings", warnings,
                "bankConnection", banks.isEmpty() ? "NONE" : banks.get(0).name(), "bankLive", bank.isPresent(), "configured", !accounts.isEmpty());
    }

    private static void bucket(long[] arr, LocalDate asOf, LocalDate due, long amount) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(asOf, due);
        int w = days <= 0 ? 0 : (int) ((days - 1) / 7);
        if (amount > 0 && w < arr.length) arr[w] += amount;   // beyond the horizon: not in the forecast
    }
}
