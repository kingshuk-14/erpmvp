package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * CO-013: manual cost reposting. A posted reposting moves an amount from one cost centre and cost element to another as two cost-centre actuals (a credit and a debit) that net to zero; nothing reaches the
 * ledger, and the difference between the two sides is always nil. A statistical reposting (only with co.repost.allow_statistical) is recorded and moves nothing. The reason is mandatory.
 */
@Service
public class RepostService {
    private final CostingService costing;
    private final OrgDirectory org;
    private final ConfigApi config;
    private final RecordStores stores;

    public RepostService(CostingService costing, OrgDirectory org, ConfigApi config, RecordStores stores) { this.costing = costing; this.org = org; this.config = config; this.stores = stores; }

    public Doc beforeSave(Doc d) {
        List<String> e = new ArrayList<>();
        String from = Data.str(d.data(), "fromCostCentre"), to = Data.str(d.data(), "toCostCentre"), fe = Data.str(d.data(), "fromCostElement"), te = Data.str(d.data(), "toCostElement") == null ? fe : Data.str(d.data(), "toCostElement");
        if (!org.costCentreExists(from)) e.add("Cost centre " + from + " does not exist.");
        if (!org.costCentreExists(to)) e.add("Cost centre " + to + " does not exist.");
        if (from.equals(to) && fe.equals(te)) e.add("Nothing moves: the from and to cost centre and cost element are the same.");
        if (Data.lng(d.data(), "amount") <= 0) e.add("The amount must be positive.");
        if (Data.str(d.data(), "reason") == null || Data.str(d.data(), "reason").isBlank()) e.add("The reason is required.");
        if ("YES".equals(Data.str(d.data(), "statistical")) && !config.bool(CoA1.CFG_REPOST_STAT, "*")) e.add("Statistical repostings are not allowed (co.repost.allow_statistical is off).");
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(true)) e.add("Repostings are in the company currency.");
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
        return d;
    }

    public Doc post(Doc d, String actor) {
        if ("YES".equals(Data.str(d.data(), "statistical"))) return d.put("actuals", List.of()).put("statisticalNote", "Recorded only: nothing was moved.");
        String from = Data.str(d.data(), "fromCostCentre"), to = Data.str(d.data(), "toCostCentre"), fe = Data.str(d.data(), "fromCostElement"), te = Data.str(d.data(), "toCostElement") == null ? fe : Data.str(d.data(), "toCostElement");
        long amount = Data.lng(d.data(), "amount");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "postingDate"));
        costing.guardRepost(from, to, date, fe, te);
        String source = "repost:" + d.number();
        List<String> made = new ArrayList<>();
        made.add(costing.postTagged(from, d.companyCode(), date, fe, -amount, d.currency(), source, "Reposting " + d.number() + ": " + Data.str(d.data(), "reason"), actor, Map.of("reposting", d.number())).number());
        made.add(costing.postTagged(to, d.companyCode(), date, te, amount, d.currency(), source, "Reposting " + d.number() + ": " + Data.str(d.data(), "reason"), actor, Map.of("reposting", d.number())).number());
        return d.put("actuals", made);
    }

    public Doc reverse(Doc d, String actor) {
        if (d.data().get("actuals") instanceof List<?> l) for (Object n : l) costing.reverseOne(String.valueOf(n), actor);
        return d;
    }

    /** Net of all postings of the reposting (nil by construction); shown on the document. */
    public long net(String number) { return costing.actualBySource("repost:" + number); }
}
