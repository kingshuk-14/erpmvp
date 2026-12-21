package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.co.api.CoSettlementApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Controlling as the receiver of settled cost (PS-034, CO-046): a cost centre or an internal order gets a cost-centre actual that names where it came from, a profitability segment gets a profitability line.
 * Everything a settlement posts carries the settlement number as its source, so {@link #reverseBySource} can undo exactly that. Joins the caller's transaction.
 */
@Service
public class CoSettlementService implements CoSettlementApi {
    /** Cost element of the actuals a settlement posts at the receiving cost centre or order. */
    public static final String ELEMENT_IN = "SETTLEMENT_RECEIVED";
    private final RecordStores stores;
    private final CostingService costing;
    private final OrgDirectory org;
    private final CoPaService pa;

    public CoSettlementService(RecordStores stores, CostingService costing, OrgDirectory org, CoPaService pa) { this.stores = stores; this.costing = costing; this.org = org; this.pa = pa; }

    private RecordStore store() { return stores.of("co"); }

    @Override
    public List<String> check(String type, String code, String companyCode, Map<String, String> characteristics, String valueField) {
        List<String> e = new ArrayList<>();
        switch (type == null ? "" : type) {
            case "COST_CENTRE" -> {
                if (!org.costCentreExists(code)) e.add("Cost centre " + code + " does not exist or is inactive.");
                else if (store().find("ref." + CoDocTypes.CC_ASSIGNMENT, code).filter(d -> "ACTIVE".equals(d.status())).isEmpty()) e.add("Cost centre " + code + " has no assignment in Controlling.");
            }
            case "ORDER" -> {
                Doc o = store().find(CoDocTypes.INTORDER, code).orElse(null);
                if (o == null) e.add("Internal order " + code + " does not exist.");
                else {
                    if (!"RELEASED".equals(o.status())) e.add("Internal order " + code + " is " + o.status() + "; it can only receive cost while released.");
                    if (companyCode != null && !companyCode.equals(o.companyCode())) e.add("Internal order " + code + " belongs to company code " + o.companyCode() + ".");
                }
            }
            case "SEGMENT" -> {
                try {
                    CoPaService.Def d = pa.def(code);
                    String vf = valueField != null ? valueField : Data.str(d.concern().data(), "settlementValueField");
                    if (vf == null) e.add("Operating concern " + code + " names no value field for settled cost (settlementValueField) and the rule names none.");
                    else if (!d.values().containsKey(vf)) e.add("Value field " + vf + " is not defined in operating concern " + code + ".");
                    e.addAll(pa.checkChars(d, pa.derive(d, characteristics)));
                } catch (PlatformException.Invalid ex) { e.add(ex.getMessage()); }
            }
            default -> e.add("A receiver of type " + type + " is not served by Controlling.");
        }
        return e;
    }

    @Override
    public void receive(Receipt r, String actor) {
        List<String> problems = check(r.type(), r.code(), r.companyCode(), r.characteristics(), r.valueField());
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems);
        Map<String, Object> tag = new LinkedHashMap<>(Data.mapOf("settledFromProject", r.fromProject(), "settledFromWbs", r.fromWbs()));
        switch (r.type()) {
            case "COST_CENTRE" -> costing.postTagged(r.code(), r.companyCode(), r.date(), ELEMENT_IN, r.amount(), r.currency(), r.source(), r.text(), actor, tag);
            case "ORDER" -> {
                Doc o = store().find(CoDocTypes.INTORDER, r.code()).orElseThrow();
                tag.put("internalOrder", o.number());
                costing.postTagged(Data.str(o.data(), "costCentre"), r.companyCode(), r.date(), ELEMENT_IN, r.amount(), r.currency(), r.source(), r.text(), actor, tag);
            }
            default -> {
                CoPaService.Def d = pa.def(r.code());
                String vf = r.valueField() != null ? r.valueField() : Data.str(d.concern().data(), "settlementValueField");
                pa.post(r.code(), r.companyCode(), r.date(), r.characteristics(), Map.of(vf, r.amount()), r.source(), null, r.text(), actor);
            }
        }
    }

    @Override
    public void reverseBySource(String companyCode, String source, LocalDate date, String actor) {
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(companyCode).status("POSTED").data("source", source).limit(100_000))) {
            Map<String, Object> tag = new LinkedHashMap<>();
            for (String k : new String[] {"internalOrder", "settledFromProject", "settledFromWbs"}) if (a.data().get(k) != null) tag.put(k, a.data().get(k));
            costing.postTagged(Data.str(a.data(), "costCentre"), companyCode, date, Data.str(a.data(), "costElement"), -a.amount(), a.currency(), source, "Reversal of " + a.number(), actor, tag);
        }
        pa.reverseBySource(source, actor);
    }
}
