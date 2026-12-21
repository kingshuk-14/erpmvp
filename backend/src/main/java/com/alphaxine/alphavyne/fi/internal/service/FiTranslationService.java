package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath;
import com.alphaxine.alphavyne.platform.masterdata.api.ExchangeRates;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Currency translation of a company's leading-ledger trial balance (FI-142). Assets and liabilities use the closing rate type, income and expense the average rate type, equity the historical rate type; all three
 * rate types are configuration and the report is refused while one is unset or a rate is missing. The difference that makes the translated trial balance balance is the cumulative translation adjustment.
 * Report only: nothing is posted. Limitation: equity is translated at the rate of the historical type valid on the report date (the history of equity movements is not tracked).
 */
@Component
public class FiTranslationService {
    private final LedgerStore ledger;
    private final ConfigApi config;
    private final ExchangeRates rates;
    private final MasterDataDirectory master;

    public FiTranslationService(LedgerStore ledger, ConfigApi config, ExchangeRates rates, MasterDataDirectory master) { this.ledger = ledger; this.config = config; this.rates = rates; this.master = master; }

    private String type(String key, String company) {
        String t = config.string(key, company);
        if (t == null || t.isBlank()) throw new PlatformException.Conflict("Currency translation needs the exchange-rate type in " + key + "; it is not set.");
        return t;
    }

    private BigDecimal rate(String from, String to, String type, LocalDate on) {
        if (from.equals(to)) return BigDecimal.ONE;
        return rates.rate(from, to, type, on).map(CurrencyMath::storedScale).orElseThrow(() -> new PlatformException.Conflict("No exchange rate " + from + " to " + to + " of type " + type + " on or before " + on + "; add it under Master data > Exchange rates."));
    }

    private int units(String cur) { return master.currencyMinorUnits(cur).orElseThrow(() -> new PlatformException.Invalid("Currency " + cur + " is unknown or inactive.")); }

    public Map<String, Object> translate(String companyCode, String target, LocalDate asOf) {
        if (!config.bool(FiW3Currency.CFG_TRANSLATION, companyCode)) throw new PlatformException.Conflict("Currency translation is switched off (" + FiW3Currency.CFG_TRANSLATION + ").");
        Company c = ledger.company(companyCode).orElseThrow(() -> new PlatformException.Invalid("Company code " + companyCode + " does not exist."));
        String closing = type(FiW3Currency.CFG_CLOSING_TYPE, companyCode), average = type(FiW3Currency.CFG_AVERAGE_TYPE, companyCode), hist = type(FiW3Currency.CFG_HISTORICAL_TYPE, companyCode);
        String local = c.localCurrency();
        int fu = units(local), tu = units(target);
        Map<String, Account> accounts = new HashMap<>();
        for (Account a : ledger.accounts()) accounts.put(a.code(), a);
        Map<String, Object> out = new TreeMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        long localSum = 0, translatedSum = 0;
        var bal = new TreeMap<>(ledger.balances(companyCode, Ledger.IND_AS, null, asOf, LedgerStore.Basis.LOCAL, true));
        for (var en : bal.entrySet()) {
            long net = en.getValue().debit() - en.getValue().credit();
            Account a = accounts.get(en.getKey());
            AccountType t = a != null ? a.type() : AccountType.ofCode(en.getKey());
            String rt = switch (t) { case ASSET, LIABILITY -> closing; case INCOME, EXPENSE -> average; case EQUITY -> hist; };
            BigDecimal r = rate(local, target, rt, asOf);
            long tr = CurrencyMath.convert(net, fu, tu, r);
            localSum += net; translatedSum += tr;
            rows.add(Data.mapOf("account", en.getKey(), "name", a == null ? "" : a.name(), "rateType", rt, "rate", r.toPlainString(), "local", net, "translated", tr));
        }
        long cta = -translatedSum;
        out.put("companyCode", companyCode); out.put("localCurrency", local); out.put("targetCurrency", target); out.put("asOf", asOf.toString());
        out.put("rows", rows); out.put("localBalance", localSum); out.put("translatedBalanceBeforeCta", translatedSum); out.put("cumulativeTranslationAdjustment", cta);
        out.put("note", "Report only: nothing is posted. The adjustment is the debit (positive) or credit (negative) balance that makes the translated trial balance balance.");
        return out;
    }

    /**
     * Balance of the accounts by transaction currency next to the local value (FI-016). Rows carry the account's currency setting and whether the postings found obey it, so a setting added late shows the older postings that break it.
     * Report only. Leading ledger, entries up to {@code asOf}; opening, migration and closing entries are included in the balance and exempt from the breach list, as they are from the check.
     */
    public Map<String, Object> accountCurrencyBalances(String companyCode, String account, LocalDate asOf, java.util.function.Function<String, Map<String, Object>> setting) {
        if (!config.bool(FiW3Currency.CFG_ACCOUNT_CURRENCY, companyCode)) throw new PlatformException.Conflict("Account currency is switched off (" + FiW3Currency.CFG_ACCOUNT_CURRENCY + ").");
        Company c = ledger.company(companyCode).orElseThrow(() -> new PlatformException.Invalid("Company code " + companyCode + " does not exist."));
        Map<String, long[]> byCur = new TreeMap<>();
        List<Map<String, Object>> breaches = new ArrayList<>();
        Map<String, Object> rule = setting.apply(account);
        String mode = rule == null ? null : Data.str(rule, "mode");
        String allowed = mode == null ? null : "LOCAL_ONLY".equals(mode) ? c.localCurrency() : Data.str(rule, "currency");
        for (var e : ledger.entries(companyCode)) {
            if (asOf != null && e.date().isAfter(asOf)) continue;
            boolean system = e.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.OPENING || e.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.MIGRATION || e.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.CLOSING;
            for (var l : e.lines()) {
                if (!account.equals(l.account())) continue;
                String cur = l.currency() == null ? c.localCurrency() : l.currency();
                long[] v = byCur.computeIfAbsent(cur, k -> new long[2]);
                v[0] += l.txnDebit() - l.txnCredit(); v[1] += l.debit() - l.credit();
                if (allowed != null && !allowed.equals(cur) && !system) breaches.add(Data.mapOf("entry", e.number(), "date", e.date().toString(), "currency", cur, "allowed", allowed));
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        byCur.forEach((k, v) -> rows.add(Data.mapOf("currency", k, "transactionBalance", v[0], "localBalance", v[1])));
        Map<String, Object> out = new TreeMap<>();
        out.put("companyCode", companyCode); out.put("account", account); out.put("localCurrency", c.localCurrency()); out.put("setting", mode == null ? "NONE" : mode); out.put("allowedCurrency", allowed == null ? "" : allowed);
        out.put("rows", rows); out.put("breaches", breaches); out.put("note", "Report only. The transaction balance is in the currency of each row; revaluation of foreign balances is the separate period-end run.");
        return out;
    }
}
