package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath;
import com.alphaxine.alphavyne.platform.masterdata.api.ExchangeRates;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * PS-031 foreign-currency project result: invoiced value (posted project invoices, net plus retention) less posted project cost, in the project currency and in a second currency, converted at the rate of each document's
 * date (the historical result) and at the report date (the closing view); the difference is the exchange effect. A document without a rate for its date is listed and the converted totals are marked incomplete: no rate is guessed.
 * Management information, not a ledger valuation. Off by default.
 */
@Service
public class PsFxMarginService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final ProjectBillingApi billing;
    private final ExchangeRates rates;
    private final MasterDataDirectory master;

    public PsFxMarginService(RecordStores stores, ConfigApi config, ProjectBillingApi billing, ExchangeRates rates, MasterDataDirectory master) { this.stores = stores; this.config = config; this.billing = billing; this.rates = rates; this.master = master; }

    public Map<String, Object> report(String project, String toCurrency, LocalDate asOfIn, LocalDate today) {
        Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.Invalid("Project " + project + " does not exist."));
        if (!config.bool(PsW3.CFG_FX_MARGIN, prj.companyCode())) throw new PlatformException.Conflict("The project result in a second currency is switched off (" + PsW3.CFG_FX_MARGIN + ").");
        if (toCurrency == null || toCurrency.isBlank()) throw new PlatformException.Invalid("Name the currency to show the result in.");
        String to = toCurrency.trim().toUpperCase(), from = prj.currency(), type = config.string(PsW3.CFG_FX_RATE_TYPE, prj.companyCode());
        if (type == null || type.isBlank()) type = ExchangeRates.STANDARD;
        LocalDate asOf = asOfIn == null ? today : asOfIn;
        int fu = master.currencyMinorUnits(from).orElseThrow(() -> new PlatformException.Invalid("Currency " + from + " is not defined.")), tu = master.currencyMinorUnits(to).orElseThrow(() -> new PlatformException.Invalid("Currency " + to + " is not defined."));
        List<Object> missing = new ArrayList<>();
        long rev = 0, cost = 0, revH = 0, costH = 0, revC = 0, costC = 0;
        boolean complete = true;
        Optional<BigDecimal> closing = rates.rate(from, to, type, asOf);
        if (closing.isEmpty()) { complete = false; missing.add(Data.mapOf("document", "(report date)", "date", asOf.toString(), "from", from, "to", to)); }
        for (ProjectBillingApi.Posted p : billing.posted(project)) {
            if (p.date().isAfter(asOf)) continue;
            long v = p.work();
            rev += v;
            Optional<BigDecimal> r = rates.rate(from, to, type, p.date());
            if (r.isEmpty()) { complete = false; missing.add(Data.mapOf("document", p.number(), "date", p.date().toString(), "from", from, "to", to)); continue; }
            revH += CurrencyMath.convert(v, fu, tu, CurrencyMath.storedScale(r.get()));
        }
        for (Doc c : stores.of("ps").list(RecordStore.Query.of(PsDocTypes.COST).status("POSTED").data("project", project).limit(200_000))) {
            if (c.docDate() == null || c.docDate().isAfter(asOf)) continue;
            cost += c.amount();
            Optional<BigDecimal> r = rates.rate(from, to, type, c.docDate());
            if (r.isEmpty()) { complete = false; missing.add(Data.mapOf("document", c.number(), "date", c.docDate().toString(), "from", from, "to", to)); continue; }
            costH += CurrencyMath.convert(c.amount(), fu, tu, CurrencyMath.storedScale(r.get()));
        }
        if (closing.isPresent()) { revC = CurrencyMath.convert(rev, fu, tu, CurrencyMath.storedScale(closing.get())); costC = CurrencyMath.convert(cost, fu, tu, CurrencyMath.storedScale(closing.get())); }
        Map<String, Object> out = Data.mapOf("project", project, "projectCurrency", from, "reportCurrency", to, "rateType", type, "asOf", asOf.toString(), "complete", complete, "missingRates", missing,
                "invoiced", rev, "cost", cost, "result", rev - cost, "note", "Management information. Historical = each document at the rate of its own date; closing = everything at the rate of the report date. Nothing is posted.");
        if (complete) {
            out.put("invoicedHistorical", revH); out.put("costHistorical", costH); out.put("resultHistorical", revH - costH);
            out.put("invoicedClosing", revC); out.put("costClosing", costC); out.put("resultClosing", revC - costC);
            out.put("exchangeEffect", (revC - costC) - (revH - costH));
        }
        return out;
    }
}
