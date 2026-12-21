package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.co.api.CoW3;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * CO-027: settles an internal order to the ledger (event CO_SETTLEMENT_GL, determination group in the receiver) or capitalises a capex order to an asset under construction through
 * {@link AssetCapitalisation}. Both are off by default and fail closed: a missing event mapping or a missing fixed-asset service refuses before any cost moves.
 */
@Component
public class OrderLedgerBridge {
    private final ConfigApi config;
    private final PostingApi posting;
    private final List<AssetCapitalisation> capitalisers;

    public OrderLedgerBridge(ConfigApi config, PostingApi posting, List<AssetCapitalisation> capitalisers) { this.config = config; this.posting = posting; this.capitalisers = capitalisers; }

    private AssetCapitalisation capitaliser(String companyCode) {
        return capitalisers.stream().filter(c -> c.availableFor(companyCode)).findFirst().orElseThrow(() -> new PlatformException.Conflict("Capitalisation to an asset needs the Fixed Assets settlement (not available yet); nothing was posted."));
    }

    private static PostingRequest request(Doc o, String receiver, long amount, String currency, LocalDate date, String key, String actor) {
        return new PostingRequest("CO_SETTLEMENT_GL", o.companyCode(), date, currency, "co", "ORDER_SETTLEMENT", key, null, "Settlement of order " + o.number(), o.number(),
                Map.of("materialGroup", receiver), List.of(new PostingRequest.Item("VALUE", amount)), List.of(), actor).withLedgerDimensions(LineDimensions.of(Data.str(o.data(), "costCentre"), null, null, null, null));
    }

    /** Refuses (nothing posted) when the switch is off, the order is not capex (asset), or the posting cannot be made. */
    public void preflight(Doc o, String type, String receiver, long amount, String currency, LocalDate date, String key, String actor) {
        if (amount < 0) throw new PlatformException.Invalid("A " + type + " receiver cannot take a credit (order " + o.number() + ").");
        if ("GL".equals(type)) {
            if (!config.bool(CoW3.CFG_ORDER_TO_LEDGER, o.companyCode())) throw new PlatformException.Conflict("Settlement of order " + o.number() + " to the ledger is switched off (" + CoW3.CFG_ORDER_TO_LEDGER + ").");
            PostingPreview pv = posting.simulate(request(o, receiver, amount, currency, date, key + "-probe", actor));
            if (!pv.ok()) throw new PlatformException.Invalid(pv.errors());
        } else {
            if (!config.bool(CoW3.CFG_ORDER_TO_AUC, o.companyCode())) throw new PlatformException.Conflict("Capitalisation of order " + o.number() + " is switched off (" + CoW3.CFG_ORDER_TO_AUC + ").");
            if (!"CAPEX".equals(Data.str(o.data(), "orderType"))) throw new PlatformException.Invalid("Only a capex order is capitalised to an asset under construction.");
            capitaliser(o.companyCode());
        }
    }

    /** Makes the posting; returns the document number of the ledger or asset side. */
    public String settle(Doc o, String type, String receiver, long amount, String currency, LocalDate date, String key, String actor) {
        if ("GL".equals(type)) {
            PostingResult r = posting.post(request(o, receiver, amount, currency, date, key, actor));
            return r.documentNumber();
        }
        AssetCapitalisation.Result r = capitaliser(o.companyCode()).capitalise(new AssetCapitalisation.Request(o.companyCode(), receiver, amount, currency, date, "co", "ORDER_SETTLEMENT", key, "Capitalisation of capex order " + o.number(),
                LineDimensions.of(Data.str(o.data(), "costCentre"), null, null, null, null), actor));
        return r.documentNumber();
    }
}
