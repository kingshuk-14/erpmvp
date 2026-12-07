package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath;
import com.alphaxine.alphavyne.platform.masterdata.api.ExchangeRates;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Currency conversion for postings. The rule is {@link CurrencyMath#convert}: exact BigDecimal arithmetic, round half up to the
 * target currency's minor unit. Rates come from the masterdata rate table (rate type M) and are used at the 10-decimal precision
 * in which they are stored on the journal line, so any posted line can be re-computed from its stored rate.
 */
@Component
public class FxConverter {
    private final MasterDataDirectory masterData;
    private final ExchangeRates rates;

    public FxConverter(MasterDataDirectory masterData, ExchangeRates rates) {
        this.masterData = masterData;
        this.rates = rates;
    }

    public boolean currencyExists(String code) { return masterData.currencyExists(code); }

    public int minorUnits(String currency) {
        return masterData.currencyMinorUnits(currency).orElseThrow(() -> new LedgerException("Currency " + currency + " is unknown or inactive."));
    }

    /** Rate that converts 1 unit of {@code from} into {@code to} on {@code on}; 1 for the same currency. */
    public BigDecimal rate(String from, String to, LocalDate on) {
        if (from.equals(to)) return BigDecimal.ONE;
        BigDecimal r = rates.rate(from, to, ExchangeRates.STANDARD, on).orElseThrow(() ->
                new LedgerException("No exchange rate " + from + " to " + to + " (rate type " + ExchangeRates.STANDARD + ") on or before " + on
                        + ". Add it under Master data > Exchange rates."));
        BigDecimal stored = CurrencyMath.storedScale(r);
        if (stored.signum() <= 0) throw new LedgerException("Exchange rate " + from + "/" + to + " is too small to use.");
        return stored;
    }

    /** @throws LedgerException if the converted amount does not fit. */
    public long convert(long minor, String from, String to, BigDecimal rate) {
        try {
            return CurrencyMath.convert(minor, minorUnits(from), minorUnits(to), rate);
        } catch (ArithmeticException e) {
            throw new LedgerException("Amount " + minor + " " + from + " is too large to convert to " + to + ".");
        }
    }
}
