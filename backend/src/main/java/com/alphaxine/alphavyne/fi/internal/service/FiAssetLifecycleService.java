package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.AreaDepreciation;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-111 retirement (sale, scrap, without revenue; whole or part of an asset) and FI-113 impairment, its reversal and a revaluation that nets increases against earlier losses (Ind AS 16 and 36).
 * Retirement of a part removes the same share of cost, accumulated depreciation and residual value from the asset and from its area values. A sale posts the existing ASSET_DISPOSAL event; scrapping and
 * retirement without revenue post ASSET_SCRAP (its own loss account). Impairment is credited to accumulated depreciation (the depreciable amount falls prospectively) and tracked on the asset
 * (impairAccum) so a reversal cannot exceed it. All behind switches that ship off (fi.asset.retirement.enabled, fi.asset.impairment.enabled). GST on the sale of an asset is not computed (A-1380).
 */
@Service
public class FiAssetLifecycleService {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final DocumentLinks links;
    private final Clock clock;

    public FiAssetLifecycleService(RecordStores stores, PostingApi posting, ConfigApi config, OrgDirectory org, DocumentLinks links, Clock clock) {
        this.stores = stores; this.posting = posting; this.config = config; this.org = org; this.links = links; this.clock = clock;
    }

    private RecordStore st() { return stores.of("fi"); }

    private void local(Doc d) {
        String l = org.companyCurrency(d.companyCode()).orElse(null);
        if (l != null && d.currency() != null && !l.equals(d.currency())) throw new PlatformException.Invalid("Amounts are in the company currency (" + l + ").");
    }

    private Doc asset(Doc d) {
        Doc a = st().findForUpdate(FiDocTypes.ASSET, Data.str(d.data(), "asset")).orElseThrow(() -> new PlatformException.Invalid("Asset " + Data.str(d.data(), "asset") + " does not exist."));
        if (!a.companyCode().equals(d.companyCode())) throw new PlatformException.Invalid("Asset " + a.number() + " belongs to company code " + a.companyCode() + ".");
        if (!"ACTIVE".equals(a.status())) throw new PlatformException.Invalid("Asset " + a.number() + " is " + a.status() + "; only an active asset can be retired or adjusted.");
        return a;
    }

    Doc beforeSaveRetire(Doc d) {
        local(d);
        long pct = Data.lng(d.data(), "percentBp");
        if (pct < 1 || pct > 10_000) throw new PlatformException.Invalid("The share retired is between 1 and 10000 basis points.");
        long proceeds = Data.lng(d.data(), "proceeds");
        if (proceeds < 0) throw new PlatformException.Invalid("Proceeds cannot be negative.");
        if ("WITHOUT_REVENUE".equals(Data.str(d.data(), "retirementType")) && proceeds != 0) throw new PlatformException.Invalid("A retirement without revenue has no proceeds.");
        return d;
    }

    Doc beforeSaveImpair(Doc d) {
        local(d);
        if (Data.lng(d.data(), "targetCarrying") < 0) throw new PlatformException.Invalid("The target carrying amount cannot be negative.");
        return d;
    }

    private void ensureDepreciated(Doc a, LocalDate date) {
        YearMonth lastNeeded = YearMonth.from(date).minusMonths(1);
        String done = Data.str(a.data(), "depreciatedTo");
        YearMonth start = AssetService.startMonth(LocalDate.parse(Data.str(a.data(), "acquisitionDate")), config.string(FiConfigKeys.DEPRECIATION_START, a.companyCode()));
        boolean fully = Data.lng(a.data(), "monthsDepreciated") > 0 && "STRAIGHT_LINE".equals(Data.str(a.data(), "method")) && Data.lng(a.data(), "monthsDepreciated") >= Data.lng(a.data(), "lifeMonths");
        if (!fully && !lastNeeded.isBefore(start) && (done == null || YearMonth.parse(done).isBefore(lastNeeded)))
            throw new PlatformException.Invalid("Run depreciation up to " + lastNeeded + " first (depreciated to " + (done == null ? "nothing" : done) + ").");
    }

    // ---- retirement -------------------------------------------------------------------------------------------------------------

    Doc retire(Doc d, Principal by) {
        if (!config.bool(FiW3Assets.CFG_RETIRE, d.companyCode())) throw new PlatformException.Conflict("Asset retirement is switched off (" + FiW3Assets.CFG_RETIRE + ").");
        beforeSaveRetire(d);
        Doc a = asset(d);
        LocalDate date = LocalDate.parse(Data.str(d.data(), "retirementDate"));
        if (date.isBefore(LocalDate.parse(Data.str(a.data(), "acquisitionDate")))) throw new PlatformException.Invalid("The retirement date is before the acquisition date.");
        ensureDepreciated(a, date);
        long pct = Data.lng(d.data(), "percentBp"), proceeds = Data.lng(d.data(), "proceeds");
        boolean whole = pct == 10_000;
        String type = Data.str(d.data(), "retirementType");
        long gross = W3.gross(a), accum = Data.lng(a.data(), "accumDep");
        long costRem = whole ? gross : AreaDepreciation.share(gross, pct), accRem = whole ? accum : AreaDepreciation.share(accum, pct);
        long nbv = costRem - accRem, result = proceeds - nbv;
        List<PostingRequest.Item> items = new ArrayList<>();
        items.add(new PostingRequest.Item("COST", costRem));
        if (accRem > 0) items.add(new PostingRequest.Item("ACCUM", accRem));
        if (proceeds > 0) items.add(new PostingRequest.Item("PROCEEDS", proceeds));
        if (result > 0) items.add(new PostingRequest.Item("GAIN", result));
        if (result < 0) items.add(new PostingRequest.Item("LOSS", -result));
        String event = "SALE".equals(type) ? BusinessEvents.ASSET_DISPOSAL : FiW3Assets.EV_SCRAP;
        PostingResult r = posting.post(new PostingRequest(event, a.companyCode(), date, a.currency(), "fi", "FI_ASSET_RETIRE", d.number(), null, (whole ? "Retirement " : "Partial retirement ") + a.number() + " " + type, Data.str(d.data(), "reason"),
                Map.of("materialGroup", Data.str(a.data(), "assetClass")), items, List.of(new DocumentRef("FI_ASSET", a.number())), by.username()));
        Instant now = clock.instant();
        Map<String, Object> ad = W3.copy(a.data());
        List<Map<String, Object>> hist = W3.list(a.data(), "retirements");
        hist.add(Data.mapOf("document", d.number(), "date", date.toString(), "percentBp", pct, "cost", costRem, "accumulated", accRem, "proceeds", proceeds, "result", result, "type", type, "financeDocument", r.documentNumber()));
        ad.put("retirements", hist);
        String status = "ACTIVE";
        if (whole) {
            status = "DISPOSED";
            ad.put("disposalDoc", r.documentId()); ad.put("disposalDate", date.toString()); ad.put("disposalProceeds", proceeds); ad.put("disposalResult", result);
        } else {
            long acq = Data.lng(a.data(), "acquisitionCost"), reval = Data.lng(a.data(), "revalAdj");
            long acqRem = AreaDepreciation.share(acq, pct), revalRem = costRem - acqRem;
            ad.put("acquisitionCost", acq - acqRem); ad.put("revalAdj", reval - revalRem); ad.put("accumDep", accum - accRem);
            ad.put("accumDep2", Data.lng(a.data(), "accumDep2") - AreaDepreciation.share(Data.lng(a.data(), "accumDep2"), pct));
            ad.put("residualValue", Data.lng(a.data(), "residualValue") - AreaDepreciation.share(Data.lng(a.data(), "residualValue"), pct));
            ad.put("impairAccum", Data.lng(a.data(), "impairAccum") - AreaDepreciation.share(Data.lng(a.data(), "impairAccum"), pct));
            for (Doc v : st().list(RecordStore.Query.of("ref." + FiW3Assets.ASSET_AREA).company(a.companyCode()).status("ACTIVE").data("asset", a.number()).limit(100))) {
                Map<String, Object> vd = W3.copy(v.data());
                vd.put("accum", Data.lng(v.data(), "accum") - AreaDepreciation.share(Data.lng(v.data(), "accum"), pct));
                if (v.data().get("baseValue") != null) vd.put("baseValue", Data.lng(v.data(), "baseValue") - AreaDepreciation.share(Data.lng(v.data(), "baseValue"), pct));
                if (v.data().get("residual") != null) vd.put("residual", Data.lng(v.data(), "residual") - AreaDepreciation.share(Data.lng(v.data(), "residual"), pct));
                W3.update(st(), W3.replaceData(v, vd, by.username(), now));
            }
        }
        W3.update(st(), W3.replace(a, status, ad, by.username(), now).withAmount(Data.lng(ad, "acquisitionCost")));
        links.link(new DocumentRef("FI_ASSET", a.number()), new DocumentRef(BusinessEvents.FI_DOCUMENT, r.documentId()), DocumentLinks.Kind.FOLLOW_ON, a.companyCode(), by.username());
        Map<String, Object> data = W3.copy(d.data());
        data.put("financeDocument", r.documentNumber()); data.put("costRetired", costRem); data.put("accumulatedRetired", accRem); data.put("netBookValueRetired", nbv); data.put("result", result);
        return d.withData(data).withAmount(proceeds);
    }

    // ---- impairment, reversal, revaluation ------------------------------------------------------------------------------------

    Doc adjust(Doc d, Principal by) {
        if (!config.bool(FiW3Assets.CFG_IMPAIR, d.companyCode())) throw new PlatformException.Conflict("Impairment and revaluation are switched off (" + FiW3Assets.CFG_IMPAIR + ").");
        beforeSaveImpair(d);
        Doc a = asset(d);
        LocalDate date = LocalDate.parse(Data.str(d.data(), "eventDate"));
        ensureDepreciated(a, date);
        long target = Data.lng(d.data(), "targetCarrying");
        long gross = W3.gross(a), accum = Data.lng(a.data(), "accumDep"), nbv = gross - accum;
        String kind = Data.str(d.data(), "adjustment");
        Map<String, Object> ad = W3.copy(a.data());
        Map<String, String> dims = Map.of("materialGroup", Data.str(a.data(), "assetClass"));
        PostingResult r;
        long amount;
        switch (kind) {
            case "IMPAIRMENT" -> {
                if (target >= nbv) throw new PlatformException.Invalid("The recoverable amount (" + target + ") is not below the carrying amount (" + nbv + "): no impairment.");
                amount = nbv - target;
                r = post(a, FiW3Assets.EV_IMPAIRMENT, date, List.of(new PostingRequest.Item("AMOUNT", amount)), dims, d, by);
                ad.put("accumDep", accum + amount); ad.put("impairAccum", Data.lng(a.data(), "impairAccum") + amount);
            }
            case "IMPAIRMENT_REVERSAL" -> {
                long open = Data.lng(a.data(), "impairAccum");
                if (open <= 0) throw new PlatformException.Invalid("The asset has no impairment to reverse.");
                if (target <= nbv) throw new PlatformException.Invalid("The recoverable amount (" + target + ") is not above the carrying amount (" + nbv + "): no reversal.");
                amount = Math.min(target - nbv, open);
                r = post(a, FiW3Assets.EV_IMPAIRMENT_REVERSAL, date, List.of(new PostingRequest.Item("AMOUNT", amount)), dims, d, by);
                ad.put("accumDep", accum - amount); ad.put("impairAccum", open - amount);
            }
            case "REVALUATION" -> {
                long delta = target - nbv;
                if (delta == 0) throw new PlatformException.Invalid("The fair value equals the carrying amount: nothing to revalue.");
                long surplus = Data.lng(a.data(), "revalSurplus"), lossPl = Data.lng(a.data(), "revalLossPL");
                List<PostingRequest.Item> items = new ArrayList<>();
                if (delta > 0) {
                    long toPl = Math.min(delta, lossPl), toReserve = delta - toPl;
                    items.add(new PostingRequest.Item("INCREASE", delta));
                    if (toPl > 0) items.add(new PostingRequest.Item("INCREASE_PL", toPl));
                    if (toReserve > 0) items.add(new PostingRequest.Item("INCREASE_RESERVE", toReserve));
                    ad.put("revalLossPL", lossPl - toPl); ad.put("revalSurplus", surplus + toReserve);
                } else {
                    long dec = -delta, fromReserve = Math.min(dec, surplus), toPl = dec - fromReserve;
                    items.add(new PostingRequest.Item("DECREASE", dec));
                    if (fromReserve > 0) items.add(new PostingRequest.Item("DECREASE_RESERVE", fromReserve));
                    if (toPl > 0) items.add(new PostingRequest.Item("DECREASE_PL", toPl));
                    ad.put("revalSurplus", surplus - fromReserve); ad.put("revalLossPL", lossPl + toPl);
                }
                amount = Math.abs(delta);
                r = post(a, FiW3Assets.EV_REVALUATION_NET, date, items, dims, d, by);
                ad.put("revalAdj", Data.lng(a.data(), "revalAdj") + delta);
                List<Map<String, Object>> log = W3.list(a.data(), "revalLog");
                log.add(Data.mapOf("date", date.toString(), "delta", delta));
                ad.put("revalLog", log);
            }
            default -> throw new PlatformException.Invalid("Unknown adjustment " + kind);
        }
        W3.update(st(), W3.replace(a, a.status(), ad, by.username(), clock.instant()));
        links.link(new DocumentRef("FI_ASSET", a.number()), new DocumentRef(BusinessEvents.FI_DOCUMENT, r.documentId()), DocumentLinks.Kind.FOLLOW_ON, a.companyCode(), by.username());
        Map<String, Object> data = W3.copy(d.data());
        data.put("financeDocument", r.documentNumber()); data.put("carryingBefore", nbv); data.put("amount", amount);
        return d.withData(data).withAmount(amount);
    }

    private PostingResult post(Doc a, String event, LocalDate date, List<PostingRequest.Item> items, Map<String, String> dims, Doc d, Principal by) {
        return posting.post(new PostingRequest(event, a.companyCode(), date, a.currency(), "fi", "FI_ASSET_ADJUST", d.number(), null, Data.str(d.data(), "adjustment") + " " + a.number(), Data.str(d.data(), "reason"), dims, items,
                List.of(new DocumentRef("FI_ASSET", a.number())), by.username()));
    }
}
