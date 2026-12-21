package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoOverhead;
import com.alphaxine.alphavyne.co.api.OverheadApi;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * CO-021 overhead costing on internal orders and cost centres (and the rule source of PS-024). A run is a true-up to a date: for every object and rule the charge is the rate times the base to date, less what the rule
 * already charged to that object, so postings that arrive late are charged by the next run and nothing is charged twice. Rules run in sequence order and a later rule may include the overhead element of an earlier one
 * in its base. Controlling only (cost-centre actuals); the absorbing credit goes to the rule's credit cost centre. Everything a run posts carries the run number as its source, so a reversal undoes exactly that.
 */
@Service
public class CoOverheadService implements OverheadApi {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostingService costing;
    private final OrgDirectory org;
    private final Clock clock;

    public CoOverheadService(RecordStores stores, ConfigApi config, CostingService costing, OrgDirectory org, Clock clock) { this.stores = stores; this.config = config; this.costing = costing; this.org = org; this.clock = clock; }

    private RecordStore store() { return stores.of("co"); }

    @Override public boolean enabled(String company) { return config.bool(CoOverhead.CFG_ENABLED, company); }

    private static Rule toRule(Doc d) {
        Set<String> base = new LinkedHashSet<>();
        String b = Data.str(d.data(), "baseElements");
        if (b != null) for (String s : b.split(",")) if (!s.isBlank()) base.add(s.trim());
        return new Rule(d.number(), Data.lng(d.data(), "sequence"), base, Data.lng(d.data(), "rateBp"), Data.str(d.data(), "debitElement"), Data.str(d.data(), "creditElement"), Data.str(d.data(), "creditCostCentre"));
    }

    private List<Doc> ruleDocs(String objectType, LocalDate on) {
        List<Doc> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of("ref." + CoOverhead.RULE).status("ACTIVE").limit(5000))) {
            if (!objectType.equals(Data.str(r.data(), "objectType"))) continue;
            if (on != null && (on.isBefore(LocalDate.parse(Data.str(r.data(), "validFrom"))) || (Data.str(r.data(), "validTo") != null && on.isAfter(LocalDate.parse(Data.str(r.data(), "validTo")))))) continue;
            out.add(r);
        }
        out.sort(Comparator.comparingLong((Doc r) -> Data.lng(r.data(), "sequence")).thenComparing(Doc::number));
        return out;
    }

    @Override public List<Rule> rules(String company, String objectType, LocalDate on) { return ruleDocs(objectType, on).stream().map(CoOverheadService::toRule).toList(); }

    @Override
    public void credit(Rule rule, String company, LocalDate date, long amount, String currency, String source, String text, String actor) {
        if (amount == 0) return;
        costing.postTagged(rule.creditCostCentre(), company, date, rule.creditElement(), amount, currency, source, text, actor, new LinkedHashMap<>(Data.mapOf("overheadRule", rule.code(), "overheadSide", "CREDIT")));
    }

    /** Whether a posting counts towards the base of a rule: overhead and settlement postings never count under "all elements"; a listed element counts as listed. */
    private static boolean inBase(Rule r, Doc a) {
        String el = Data.str(a.data(), "costElement");
        if (!r.baseElements().isEmpty()) return r.baseElements().contains(el) && !"CREDIT".equals(Data.str(a.data(), "overheadSide"));
        return Data.str(a.data(), "overheadRule") == null && !"settlement".equals(Data.str(a.data(), "source")) && !"ORDER_SETTLEMENT".equals(el) && !CoSettlementService.ELEMENT_IN.equals(el);
    }

    private List<Doc> orderPostings(String order, LocalDate to) {
        List<Doc> out = new ArrayList<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).status("POSTED").data("internalOrder", order).limit(100_000))) if (!a.docDate().isAfter(to)) out.add(a);
        return out;
    }

    private List<Doc> costCentrePostings(String company, String cc, LocalDate to) {
        List<Doc> out = new ArrayList<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").data("costCentre", cc).limit(100_000))) if (!a.docDate().isAfter(to) && Data.str(a.data(), "internalOrder") == null) out.add(a);
        return out;
    }

    /** What the rules would charge now: one line per object and rule with the base, the charge to date, what was charged before and the difference. */
    public Map<String, Object> calculate(String company, String objectType, String object, LocalDate to) {
        if (to == null) to = LocalDate.now(clock);
        String cur = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " does not exist."));
        List<Doc> rules = ruleDocs(objectType, to);
        List<Object> lines = new ArrayList<>();
        long total = 0;
        if (!rules.isEmpty()) {
            List<String[]> objects = new ArrayList<>();   // {object, cost centre of the charge}
            if ("ORDER".equals(objectType)) {
                for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.INTORDER).company(company).limit(50_000))) {
                    if (!List.of("RELEASED", "TECO").contains(o.status())) continue;
                    if (object != null && !object.isBlank() && !object.equals(o.number())) continue;
                    objects.add(new String[] {o.number(), Data.str(o.data(), "costCentre"), Data.str(o.data(), "orderType")});
                }
            } else {
                java.util.Set<String> seen = new java.util.TreeSet<>();
                for (Doc r : rules) { String cc = Data.str(r.data(), "costCentre"); if (cc != null && (object == null || object.isBlank() || object.equals(cc))) seen.add(cc); }
                for (String cc : seen) objects.add(new String[] {cc, cc, null});
            }
            for (String[] ob : objects) {
                List<Doc> postings = "ORDER".equals(objectType) ? orderPostings(ob[0], to) : costCentrePostings(company, ob[0], to);
                for (Doc rd : rules) {
                    if ("ORDER".equals(objectType) && Data.str(rd.data(), "orderType") != null && !Data.str(rd.data(), "orderType").equals(ob[2])) continue;
                    if ("COST_CENTRE".equals(objectType) && !ob[0].equals(Data.str(rd.data(), "costCentre"))) continue;
                    Rule r = toRule(rd);
                    long base = 0, applied = 0;
                    for (Doc a : postings) {
                        if (inBase(r, a)) base += a.amount();
                        if (r.code().equals(Data.str(a.data(), "overheadRule")) && !"CREDIT".equals(Data.str(a.data(), "overheadSide"))) applied += a.amount();
                    }
                    long due = OverheadApi.surcharge(base, r.rateBp()), delta = due - applied;
                    if (delta == 0 && base == 0) continue;
                    lines.add(new LinkedHashMap<>(Data.mapOf("object", ob[0], "costCentre", ob[1], "rule", r.code(), "base", base, "rateBp", r.rateBp(), "due", due, "applied", applied, "charge", delta, "debitElement", r.debitElement())));
                    total += delta;
                    // a later rule may take this charge into its base: the in-memory posting stands in for the one the run will make
                    if (delta != 0) postings = withSimulated(postings, r, ob, company, to, delta, cur);
                }
            }
        }
        return Data.mapOf("company", company, "objectType", objectType, "asOf", to.toString(), "currency", cur, "enabled", enabled(company), "lines", lines, "total", total, "rules", (long) rules.size());
    }

    private static List<Doc> withSimulated(List<Doc> postings, Rule r, String[] ob, String company, LocalDate to, long delta, String cur) {
        List<Doc> n = new ArrayList<>(postings);
        n.add(new Doc(0, CoDocTypes.ACTUAL, "SIM", company, "POSTED", null, to, cur, delta, new LinkedHashMap<>(Data.mapOf("costElement", r.debitElement(), "amount", delta, "overheadRule", r.code())), "sim", null, "sim", null, 0));
        return n;
    }

    public Doc beforeSave(Doc d, boolean creating) {
        String company = d.companyCode();
        if (!org.companyCurrency(company).map(c -> c.equals(d.currency())).orElse(false)) throw new PlatformException.Invalid("The currency must be the currency of company code " + company + ".");
        String obj = Data.str(d.data(), "object");
        if (obj != null && "COST_CENTRE".equals(Data.str(d.data(), "objectType")) && !org.costCentreExists(obj)) throw new PlatformException.Invalid("Cost centre " + obj + " does not exist.");
        return d;
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        if (!enabled(d.companyCode())) throw new PlatformException.Conflict("Overhead costing is switched off (" + CoOverhead.CFG_ENABLED + ").");
        String type = Data.str(d.data(), "objectType");
        Map<String, Object> calc = calculate(d.companyCode(), type, Data.str(d.data(), "object"), d.docDate());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) (List<?>) calc.get("lines");
        if (lines.stream().allMatch(l -> Data.lng(l, "charge") == 0)) throw new PlatformException.Invalid("Nothing to charge: no rule applies, or everything up to " + d.docDate() + " is already charged.");
        String cur = d.currency();
        Map<String, Rule> byCode = new LinkedHashMap<>();
        for (Doc r : ruleDocs(type, d.docDate())) byCode.put(r.number(), toRule(r));
        List<Object> done = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : lines) {
            long charge = Data.lng(l, "charge");
            if (charge == 0) continue;
            Rule r = byCode.get(Data.str(l, "rule"));
            Map<String, Object> tag = new LinkedHashMap<>(Data.mapOf("overheadRule", r.code(), "overheadRun", d.number(), "overheadSide", "DEBIT"));
            if ("ORDER".equals(type)) tag.put("internalOrder", Data.str(l, "object"));
            costing.postTagged(Data.str(l, "costCentre"), d.companyCode(), d.docDate(), r.debitElement(), charge, cur, d.number(), "Overhead " + r.code() + " on " + Data.str(l, "object"), by.username(), tag);
            costing.postTagged(r.creditCostCentre(), d.companyCode(), d.docDate(), r.creditElement(), -charge, cur, d.number(), "Overhead " + r.code() + " on " + Data.str(l, "object"), by.username(), new LinkedHashMap<>(Data.mapOf("overheadRule", r.code(), "overheadRun", d.number(), "overheadSide", "CREDIT")));
            done.add(l);
            total += charge;
        }
        Doc out = d.put("total", total).put("charged", done);
        return out;
    }

    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        LocalDate on = LocalDate.now(clock);
        String reason = Data.str(params, "reason");
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(d.companyCode()).status("POSTED").data("overheadRun", d.number()).limit(100_000))) {
            Map<String, Object> tag = new LinkedHashMap<>();
            for (String k : new String[] {"internalOrder", "overheadRule", "overheadSide"}) if (a.data().get(k) != null) tag.put(k, a.data().get(k));
            tag.put("overheadReversal", d.number());
            costing.postTagged(Data.str(a.data(), "costCentre"), d.companyCode(), on, Data.str(a.data(), "costElement"), -a.amount(), a.currency(), d.number() + "-REV", "Reversal of overhead " + d.number() + ": " + reason, by.username(), tag);
        }
        return d.put("reversalReason", reason).put("reversedBy", by.username());
    }

    /**
     * CO-035: a cost estimate split into cost components. Material and activity come from the estimate; each PRODUCT rule adds an overhead component on its base (the virtual elements MATERIAL and ACTIVITY, or the
     * overhead element of a rule with a lower sequence; blank = material and activity). The estimate itself and its total unit cost are not changed: the split is a read-only view with the total including overhead.
     */
    public Map<String, Object> components(String estimateNumber, LocalDate on) {
        Doc e = store().find(CoDocTypes.ESTIMATE, estimateNumber).orElseThrow(() -> new PlatformException.NotFound("Cost estimate " + estimateNumber + " does not exist."));
        long mat = Data.lng(e.data(), "materialUnit"), act = Data.lng(e.data(), "activityUnit");
        Map<String, Long> element = new LinkedHashMap<>();
        element.put(CoOverhead.EL_MATERIAL, mat); element.put(CoOverhead.EL_ACTIVITY, act);
        List<Object> comps = new ArrayList<>();
        comps.add(Data.mapOf("component", "Material", "element", CoOverhead.EL_MATERIAL, "baseUnit", 0L, "rateBp", 0L, "amountUnit", mat));
        comps.add(Data.mapOf("component", "Activity", "element", CoOverhead.EL_ACTIVITY, "baseUnit", 0L, "rateBp", 0L, "amountUnit", act));
        long overhead = 0;
        LocalDate d = on == null ? LocalDate.parse(Data.str(e.data(), "costingDate")) : on;
        for (Rule r : rules(e.companyCode(), "PRODUCT", d)) {
            long base = 0;
            if (r.baseElements().isEmpty()) base = mat + act;
            else for (String b : r.baseElements()) base += element.getOrDefault(b, 0L);
            long amount = OverheadApi.surcharge(base, r.rateBp());
            element.merge(r.debitElement(), amount, Long::sum);
            comps.add(Data.mapOf("component", r.code(), "element", r.debitElement(), "baseUnit", base, "rateBp", r.rateBp(), "amountUnit", amount));
            overhead += amount;
        }
        return Data.mapOf("company", e.companyCode(), "estimate", e.number(), "material", Data.str(e.data(), "material"), "plant", Data.str(e.data(), "plant"), "currency", e.currency(), "components", comps, "materialUnit", mat, "activityUnit", act, "overheadUnit", overhead,
                "totalUnit", Data.lng(e.data(), "totalUnit"), "totalUnitWithOverhead", mat + act + overhead, "note", "The estimate and its standard price are unchanged; the overhead components are a management view.");
    }
}
