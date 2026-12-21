package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoIc;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** CO-072: posts an intercompany recharge in the provider and receiver company and moves the cost between their cost centres. Nothing is posted unless both ledger postings pass a dry run first. */
@Service
public class CoIcService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostingService costing;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final Clock clock;

    public CoIcService(RecordStores stores, ConfigApi config, CostingService costing, PostingApi posting, OrgDirectory org, Clock clock) {
        this.stores = stores; this.config = config; this.costing = costing; this.posting = posting; this.org = org; this.clock = clock;
    }

    private RecordStore store() { return stores.of("co"); }

    static long markup(long cost, long bp) { return java.math.BigDecimal.valueOf(cost).multiply(java.math.BigDecimal.valueOf(bp)).divide(java.math.BigDecimal.valueOf(10_000), 0, java.math.RoundingMode.HALF_UP).longValue(); }

    private Doc agreement(String code) {
        return store().find("ref." + CoIc.AGREEMENT, code == null ? "" : code.trim().toUpperCase()).filter(a -> "ACTIVE".equals(a.status())).orElseThrow(() -> new PlatformException.Invalid("Agreement " + code + " does not exist or is inactive."));
    }

    public Doc beforeSave(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        Doc a = null;
        try { a = agreement(Data.str(d.data(), "agreement")); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); }
        if (a != null) {
            if (!Data.str(a.data(), "providerCompany").equals(d.companyCode())) errors.add("The provider company code of agreement " + a.number() + " is " + Data.str(a.data(), "providerCompany") + ".");
            LocalDate dt = d.docDate();
            if (dt != null && (dt.isBefore(LocalDate.parse(Data.str(a.data(), "validFrom"))) || (Data.str(a.data(), "validTo") != null && dt.isAfter(LocalDate.parse(Data.str(a.data(), "validTo")))))) errors.add("Agreement " + a.number() + " is not valid on " + dt + ".");
            if (Data.lng(d.data(), "cost") <= 0) errors.add("The cost to recharge must be greater than zero.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long cost = Data.lng(d.data(), "cost"), mk = markup(cost, Data.lng(a.data(), "markupBp"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("markup", mk); m.put("total", cost + mk);
        return d.withData(m);
    }

    /** What the provider cost centre collected in a period (positive actuals), the usual cost base of a recharge. */
    public Map<String, Object> proposal(String agreementCode, LocalDate from, LocalDate to) {
        Doc a = agreement(agreementCode);
        Map<String, Object> act = costing.actuals(Data.str(a.data(), "providerCompany"), from, to, Data.str(a.data(), "providerCostCentre"));
        long base = Data.lng(act, "total"), mk = markup(Math.max(0, base), Data.lng(a.data(), "markupBp"));
        return Data.mapOf("agreement", a.number(), "providerCompany", Data.str(a.data(), "providerCompany"), "providerCostCentre", Data.str(a.data(), "providerCostCentre"), "receiverCompany", Data.str(a.data(), "receiverCompany"),
                "receiverCostCentre", Data.str(a.data(), "receiverCostCentre"), "cost", base, "markupBp", Data.lng(a.data(), "markupBp"), "markup", mk, "total", Math.max(0, base) + mk);
    }

    private PostingRequest request(String event, String company, Doc d, String side, long amount, String cc, String counterpart, LocalDate date, String actor) {
        return new PostingRequest(event, company, date, d.currency(), "co", CoIc.RECHARGE, d.number() + "-" + side, null, "Intercompany recharge " + d.number() + " " + counterpart, d.number(),
                Map.of(), List.of(new PostingRequest.Item("VALUE", amount)), List.of(), actor).withLedgerDimensions(LineDimensions.of(cc, null, null, null, null));
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    private Doc post(Doc d, Principal by) {
        if (!config.bool(CoIc.CFG_ENABLED, d.companyCode())) throw new PlatformException.Conflict("Intercompany recharge is switched off (" + CoIc.CFG_ENABLED + ").");
        Doc a = agreement(Data.str(d.data(), "agreement"));
        String pc = Data.str(a.data(), "providerCompany"), rc = Data.str(a.data(), "receiverCompany"), pcc = Data.str(a.data(), "providerCostCentre"), rcc = Data.str(a.data(), "receiverCostCentre");
        if (pc.equals(rc)) throw new PlatformException.Invalid("Provider and receiver are the same company code; use an allocation cycle.");
        String c1 = org.companyCurrency(pc).orElse(null), c2 = org.companyCurrency(rc).orElse(null);
        if (c1 == null || !c1.equals(c2)) throw new PlatformException.Conflict("A recharge between companies with different currencies is not supported (" + c1 + " and " + c2 + "); nothing was posted.");
        if (!org.costCentreExists(pcc) || !org.costCentreExists(rcc)) throw new PlatformException.Invalid("A cost centre of agreement " + a.number() + " does not exist.");
        long cost = Data.lng(d.data(), "cost"), total = Data.lng(d.data(), "total");
        LocalDate date = d.docDate();
        PostingRequest prov = request("IC_RECHARGE_PROVIDER", pc, d, "P", total, pcc, "to " + rc, date, by.username()), recv = request("IC_RECHARGE_RECEIVER", rc, d, "R", total, rcc, "from " + pc, date, by.username());
        List<String> problems = new ArrayList<>();
        for (PostingRequest r : List.of(prov, recv)) { var pv = posting.simulate(r); if (!pv.ok()) problems.addAll(pv.errors()); }
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems.stream().distinct().toList());   // both dry runs first: a missing event mapping refuses before anything moves
        costing.postTagged(pcc, pc, date, CoIc.ELEMENT_SENT, -cost, c1, "ic-recharge", "Recharge " + d.number() + " to " + rc, by.username(), new LinkedHashMap<>(Data.mapOf("icRecharge", d.number())));
        costing.postTagged(rcc, rc, date, CoIc.ELEMENT_RECEIVED, total, c2, "ic-recharge", "Recharge " + d.number() + " from " + pc, by.username(), new LinkedHashMap<>(Data.mapOf("icRecharge", d.number())));
        PostingResult p1 = posting.post(prov), p2 = posting.post(recv);
        return d.put("providerDocument", p1.documentNumber()).put("receiverDocument", p2.documentNumber()).put("receiverCompany", rc).put("providerCostCentre", pcc).put("receiverCostCentre", rcc);
    }

    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        LocalDate on = LocalDate.now(clock);
        String rc = Data.str(d.data(), "receiverCompany"), reason = Data.str(params, "reason");
        long cost = Data.lng(d.data(), "cost"), total = Data.lng(d.data(), "total");
        posting.reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "providerDocument"), on, "Reversal of recharge " + d.number() + ": " + reason, "co", by.username()));
        posting.reverse(new ReversalRequest(rc, Data.str(d.data(), "receiverDocument"), on, "Reversal of recharge " + d.number() + ": " + reason, "co", by.username()));
        String cur = d.currency();
        costing.postTagged(Data.str(d.data(), "providerCostCentre"), d.companyCode(), on, CoIc.ELEMENT_SENT, cost, cur, "ic-recharge-reversal", "Reversal of " + d.number(), by.username(), new LinkedHashMap<>(Data.mapOf("icRecharge", d.number())));
        costing.postTagged(Data.str(d.data(), "receiverCostCentre"), rc, on, CoIc.ELEMENT_RECEIVED, -total, cur, "ic-recharge-reversal", "Reversal of " + d.number(), by.username(), new LinkedHashMap<>(Data.mapOf("icRecharge", d.number())));
        return d.put("reversalReason", reason).put("reversedBy", by.username());
    }
}
