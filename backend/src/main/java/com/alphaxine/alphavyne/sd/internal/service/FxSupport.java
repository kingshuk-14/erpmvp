package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.FxConfig;
import com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath;
import com.alphaxine.alphavyne.platform.masterdata.api.ExchangeRates;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Foreign-currency rules of Sales (WP-06): is a foreign currency allowed (switch sd.fx.enabled), which rate applies to a document (the rate the user keyed, rate type M, the
 * RBI reference rate of the document date; else the master-data rate of that date; never a feed, approval A-06) and conversion to the company currency. Nothing is
 * statutory here: the rate is data and the arithmetic is {@link CurrencyMath}.
 */
@Component
public class FxSupport {
    /** A resolved document rate and where it came from (ENTERED: typed on the document; MASTER_DATA: the rate table of that date). */
    public record DocRate(BigDecimal rate, String source) {}

    private final MasterDataDirectory masterData;
    private final ExchangeRates rates;
    private final OrgDirectory org;
    private final ConfigApi config;

    public FxSupport(MasterDataDirectory masterData, ExchangeRates rates, OrgDirectory org, ConfigApi config) {
        this.masterData = masterData;
        this.rates = rates;
        this.org = org;
        this.config = config;
    }

    private static BigDecimal norm(BigDecimal r) { BigDecimal s = r.stripTrailingZeros(); return s.scale() < 0 ? s.setScale(0) : s; }

    public String local(String company) {
        return org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
    }

    public boolean enabled(String company) { return config.bool(FxConfig.SD_FX_ENABLED, company); }

    public boolean foreign(String company, String currency) { return currency != null && !currency.equals(local(company)); }

    /** The rate keyed by the user, validated (positive, at most 10 decimals as stored on the ledger line), or null when blank. */
    public static BigDecimal parse(Object typed) {
        if (typed == null || String.valueOf(typed).isBlank()) return null;
        BigDecimal r;
        try { r = new BigDecimal(String.valueOf(typed).trim()); } catch (NumberFormatException e) { throw new PlatformException.Invalid("The exchange rate '" + typed + "' is not a number."); }
        if (r.signum() <= 0) throw new PlatformException.Invalid("The exchange rate must be greater than zero.");
        if (r.stripTrailingZeros().scale() > 10) throw new PlatformException.Invalid("The exchange rate has at most 10 decimals.");
        return norm(r);
    }

    /** Rate of 1 unit of {@code currency} in the company currency on {@code on}: typed, else the master-data rate (type M) on or before that date, else refused. */
    public DocRate resolve(String company, String currency, LocalDate on, Object typed) {
        BigDecimal t = parse(typed);
        if (t != null) return new DocRate(t, "ENTERED");
        String local = local(company);
        BigDecimal r = rates.rate(currency, local, ExchangeRates.STANDARD, on).orElseThrow(() -> new PlatformException.Invalid(
                "No exchange rate " + currency + " to " + local + " (rate type " + ExchangeRates.STANDARD + ", the RBI reference rate) on or before " + on + ". Type the rate on the document or add it under Master data > Exchange rates."));
        return new DocRate(norm(CurrencyMath.storedScale(r)), "MASTER_DATA");
    }

    /** Minor units of the company currency converted to {@code currency} at {@code rate} (company-currency units per 1 unit of {@code currency}), rounded half up to the minor unit. */
    public long fromLocal(String company, String currency, long localMinor, BigDecimal rate) {
        String local = local(company);
        if (currency.equals(local)) return localMinor;
        int from = masterData.currencyMinorUnits(currency).orElseThrow(() -> new PlatformException.Invalid("Currency " + currency + " is unknown or inactive."));
        int to = masterData.currencyMinorUnits(local).orElseThrow(() -> new PlatformException.Invalid("Currency " + local + " is unknown or inactive."));
        return BigDecimal.valueOf(localMinor).movePointLeft(to).divide(CurrencyMath.storedScale(rate), 12, java.math.RoundingMode.HALF_UP).movePointRight(from).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    /** Minor units of {@code currency} converted to the company currency at {@code rate}. */
    public long toLocal(String company, String currency, long minor, BigDecimal rate) {
        String local = local(company);
        if (currency.equals(local)) return minor;
        int from = masterData.currencyMinorUnits(currency).orElseThrow(() -> new PlatformException.Invalid("Currency " + currency + " is unknown or inactive."));
        int to = masterData.currencyMinorUnits(local).orElseThrow(() -> new PlatformException.Invalid("Currency " + local + " is unknown or inactive."));
        try { return CurrencyMath.convert(minor, from, to, CurrencyMath.storedScale(rate)); }
        catch (ArithmeticException e) { throw new PlatformException.Invalid("The amount is too large to convert to " + local + "."); }
    }
}
