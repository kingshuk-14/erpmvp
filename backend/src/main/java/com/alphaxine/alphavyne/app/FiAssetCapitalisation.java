package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.fi.api.AucApi;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Gives Controlling and Project System the capitalisation of settled cost (CO-027, CO-046, PS-034) on top of the Finance assets under construction ({@link AucApi}). It lives in the wiring package because Finance cannot import
 * Controlling or Projects and Controlling cannot import Finance's services. The receiver named by the settlement rule must be an OPEN asset under construction of the company; the cost line is booked with the Finance event ASSET_AUC_CAPEX
 * (asset under construction against asset acquisition clearing, which the owner maps to the same clearing account that the order or project cost settles from), idempotent per source document.
 *
 * <p>FAILS CLOSED: a settlement to an existing FIXED ASSET is refused (an asset takes cost only by settling an AuC to it, which is a Finance document), so is every request while {@code fi.asset.auc.enabled} or
 * {@code fi.asset.auc.capex_settlement_enabled} is off for the company, a currency other than the AuC currency, a closed AuC and an unknown receiver. Nothing is posted in any of these cases. {@link #availableFor} tells the caller before any cost moves.
 */
@Component
public class FiAssetCapitalisation implements AssetCapitalisation {
    private final AucApi auc;
    private final RecordStores stores;
    private final ConfigApi config;

    public FiAssetCapitalisation(AucApi auc, RecordStores stores, ConfigApi config) { this.auc = auc; this.stores = stores; this.config = config; }

    @Override public boolean available() { return true; }

    @Override
    public boolean availableFor(String companyCode) {
        return config.bool(FiW3Assets.CFG_AUC, companyCode) && config.bool(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, companyCode);
    }

    @Override
    public Result capitalise(Request r) {
        if (!availableFor(r.companyCode()))
            throw new PlatformException.Conflict("Capitalisation to an asset under construction is switched off for company code " + r.companyCode() + " (" + FiW3Assets.CFG_AUC + " and " + FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT + "); nothing was posted.");
        if (r.amount() <= 0) throw new PlatformException.Invalid("The amount to capitalise must be positive.");
        String receiver = r.asset() == null ? "" : r.asset().trim();
        Doc a = stores.of("fi").find(FiW3Assets.AUC, receiver).orElse(null);
        if (a == null) {
            if (stores.of("fi").find(FiDocTypes.ASSET, receiver).isPresent())
                throw new PlatformException.Conflict("Receiver " + receiver + " is a fixed asset. Cost reaches a fixed asset only by settling an asset under construction to it (Finance, asset under construction, settle); name the asset under construction as the receiver. Nothing was posted.");
            throw new PlatformException.Invalid("Receiver " + receiver + " is not an asset under construction of company code " + r.companyCode() + ".");
        }
        if (!a.companyCode().equals(r.companyCode())) throw new PlatformException.Invalid("Asset under construction " + receiver + " belongs to company code " + a.companyCode() + ", not " + r.companyCode() + ".");
        if (r.currency() != null && !r.currency().equals(a.currency())) throw new PlatformException.Invalid("Asset under construction " + receiver + " is kept in " + a.currency() + "; the settlement is in " + r.currency() + ".");
        AucApi.CostResult c = auc.addCost(new AucApi.CostRequest(r.companyCode(), receiver, r.date(), r.amount(), r.text(), r.sourceModule(), key(r.sourceType(), r.sourceId()), "SETTLEMENT", r.by()));
        return new Result(c.financeDocument(), c.auc());
    }

    @Override
    public void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by) {
        String key = key(sourceType, sourceId);
        for (Doc a : stores.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiW3Assets.AUC).company(companyCode).limit(20000))) {
            for (Object o : a.data().get("lineItems") instanceof java.util.List<?> l ? l : java.util.List.of()) {
                if (o instanceof java.util.Map<?, ?> m && (sourceModule + ":" + key).equals(Data.str(castMap(m), "source"))) {
                    auc.reverseCost(companyCode, a.number(), sourceModule, key, date, reason, by);
                    return;
                }
            }
        }
        throw new PlatformException.Invalid("No capitalisation of " + sourceModule + ":" + key + " exists in company code " + companyCode + "; nothing was reversed.");
    }

    private static String key(String type, String id) { return type + ":" + id; }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> castMap(java.util.Map<?, ?> m) { return (java.util.Map<String, Object>) m; }
}
