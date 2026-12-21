package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Controlling: actuals per cost and profit centre, allocation cycles, standard cost estimates from BOM, routing, prices and activity rates, and order settlement variances. */
@Service
public class CostingService implements CostingApi {
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final OrgDirectory org;
    private final PlmApi plm;
    private final StockApi stock;
    private final Clock clock;

    private final CoControlService controls;

    public CostingService(RecordStores stores, NumberingApi numbering, OrgDirectory org, PlmApi plm, StockApi stock, Clock clock) { this(stores, numbering, org, plm, stock, clock, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public CostingService(RecordStores stores, NumberingApi numbering, OrgDirectory org, PlmApi plm, StockApi stock, Clock clock, CoControlService controls) {
        this.controls = controls;
        this.stores = stores;
        this.numbering = numbering;
        this.org = org;
        this.plm = plm;
        this.stock = stock;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("co"); }

    private Optional<Doc> assignment(String costCentre) { return store().find("ref." + CoDocTypes.CC_ASSIGNMENT, costCentre).filter(d -> "ACTIVE".equals(d.status())); }

    @Override
    public long activityRatePerHour(String costCentre) { return assignment(costCentre).map(a -> a.data().get("activityRatePerHour") == null ? 0L : Data.lng(a.data(), "activityRatePerHour")).orElse(0L); }

    // ---- actuals ------------------------------------------------------------------------------------------------------------------------

    private Doc insertActual(String costCentre, String company, LocalDate date, String costElement, long amount, String currency, String source, String description, String actor, String number) {
        return insertActual(costCentre, company, date, costElement, amount, currency, source, description, actor, number, null);
    }

    /** An actual carrying extra data fields (for example the internal order it belongs to). */
    Doc postTagged(String costCentre, String company, LocalDate date, String costElement, long amount, String currency, String source, String description, String actor, Map<String, Object> extra) {
        return insertActual(costCentre, company, date, costElement, amount, currency, source, description, actor, null, extra);
    }

    private Doc insertActual(String costCentre, String company, LocalDate date, String costElement, long amount, String currency, String source, String description, String actor, String number, Map<String, Object> extra) {
        if (controls != null) controls.guardPeriod(company, date, "ACTUAL");
        Map<String, Object> m = new LinkedHashMap<>();
        if (extra != null) m.putAll(extra);
        m.put("costCentre", costCentre); m.put("companyCode", company); m.put("postingDate", date.toString()); m.put("costElement", costElement); m.put("amount", amount); m.put("currency", currency);
        m.put("source", source); if (description != null) m.put("description", description);
        assignment(costCentre).ifPresent(a -> { if (Data.str(a.data(), "profitCentre") != null) m.put("profitCentre", Data.str(a.data(), "profitCentre")); });
        if (controls != null) { String pc = controls.profitCentre(costCentre, Data.str(m, "internalOrder"), date, Data.str(m, "profitCentre")); if (pc != null) m.put("profitCentre", pc); }
        Instant at = Instant.now(clock);
        return store().insert(new Doc(0, CoDocTypes.ACTUAL, number != null ? number : numbering.next("CO_" + CoDocTypes.ACTUAL, "*", 0), company, "POSTED", null, date, currency, amount, m, actor, at, actor, at, 0));
    }

    public Doc actualBeforeSave(Doc d, boolean creating) {
        String cc = Data.str(d.data(), "costCentre");
        if (!org.costCentreExists(cc)) throw new PlatformException.Invalid("Cost centre " + cc + " does not exist or is inactive in the organisation structure.");
        if (assignment(cc).isEmpty()) throw new PlatformException.Invalid("Cost centre " + cc + " has no assignment (profit centre, activity price) under Admin Console, Module configuration, Cost-centre assignment.");
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(true)) throw new PlatformException.Invalid("Cost-centre actuals are in the company currency.");
        if (Data.lng(d.data(), "amount") == 0) throw new PlatformException.Invalid("The amount must not be zero.");
        if (controls != null && creating) { controls.guardDirect(cc, d.docDate(), Data.str(d.data(), "costElement")); controls.guardPeriod(d.companyCode(), d.docDate(), "ACTUAL"); }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        assignment(cc).ifPresent(a -> { if (Data.str(a.data(), "profitCentre") != null) m.put("profitCentre", Data.str(a.data(), "profitCentre")); });
        if (controls != null && creating) { String pc = controls.profitCentre(cc, Data.str(m, "internalOrder"), d.docDate(), Data.str(m, "profitCentre")); if (pc != null) m.put("profitCentre", pc); }
        m.put("source", "manual");
        return d.withData(m);
    }

    @Override
    public void record(Actual a, String actor) {
        if (a.amount() == 0) return;
        if (assignment(a.costCentre()).isEmpty()) throw new PlatformException.Invalid("Cost centre " + a.costCentre() + " has no assignment in Controlling (Admin Console, Module configuration, Cost-centre assignment).");
        if (controls != null) controls.guardDirect(a.costCentre(), a.date(), a.costElement());
        insertActual(a.costCentre(), a.companyCode(), a.date(), a.costElement(), a.amount(), a.currency(), a.source(), a.description(), actor, null);
    }

    @Override
    public long actualBySource(String source) {
        long sum = 0;
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).status("POSTED").data("source", source).limit(1000))) sum += a.amount();
        return sum;
    }

    /** Actuals of the company in a date range grouped by cost centre and cost element, with profit-centre totals. */
    public Map<String, Object> actuals(String company, LocalDate from, LocalDate to, String costCentre) {
        Map<String, long[]> cells = new TreeMap<>();
        Map<String, long[]> byCc = new TreeMap<>(), byPc = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(20000))) {
            LocalDate d = a.docDate();
            if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
            String cc = Data.str(a.data(), "costCentre");
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(cc)) continue;
            cells.computeIfAbsent(cc + "|" + Data.str(a.data(), "costElement"), k -> new long[1])[0] += a.amount();
            byCc.computeIfAbsent(cc, k -> new long[1])[0] += a.amount();
            byPc.computeIfAbsent(Data.str(a.data(), "profitCentre") == null ? "(none)" : Data.str(a.data(), "profitCentre"), k -> new long[1])[0] += a.amount();
        }
        List<Object> rows = new ArrayList<>(), ccRows = new ArrayList<>(), pcRows = new ArrayList<>();
        cells.forEach((k, v) -> { String[] p = k.split("\\|", 2); rows.add(Data.mapOf("costCentre", p[0], "costElement", p[1], "amount", v[0])); });
        byCc.forEach((k, v) -> ccRows.add(Data.mapOf("costCentre", k, "amount", v[0])));
        byPc.forEach((k, v) -> pcRows.add(Data.mapOf("profitCentre", k, "amount", v[0])));
        long total = byCc.values().stream().mapToLong(v -> v[0]).sum();
        return Data.mapOf("company", company, "rows", rows, "byCostCentre", ccRows, "byProfitCentre", pcRows, "total", total);
    }

    /** Posts allocation-type actuals for the activity-based costing run (same document, extra data fields). */
    Doc postAllocationActual(String costCentre, String company, LocalDate date, String costElement, long amount, String currency, String source, String description, String actor, Map<String, Object> extra) {
        return postTagged(costCentre, company, date, costElement, amount, currency, source, description, actor, extra);
    }

    /** Net primary and secondary balance of a cost centre between two dates (posted actuals only). */
    long balanceOf(String company, String costCentre, LocalDate from, LocalDate to) {
        long balance = 0;
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").data("costCentre", costCentre).limit(20000)))
            if (!a.docDate().isBefore(from) && !a.docDate().isAfter(to)) balance += a.amount();
        return balance;
    }

    /** The checks a reposting applies to both of its sides (the cost element and cost centre masters, when those switches are on). */
    void guardRepost(String fromCc, String toCc, LocalDate date, String fromElement, String toElement) {
        if (controls == null) return;
        controls.guardDirect(fromCc, date, fromElement);
        controls.guardDirect(toCc, date, toElement);
    }

    void reverseOne(String number, String actor) {
        Doc a = store().find(CoDocTypes.ACTUAL, number).orElseThrow();
        store().update(new Doc(a.id(), a.kind(), a.number(), a.companyCode(), "REVERSED", a.partnerId(), a.docDate(), a.currency(), a.amount(), a.data(), a.createdBy(), a.createdAt(), actor, Instant.now(clock), a.version()));
    }

    public Doc reverseActual(Doc d, Map<String, Object> params) { return d.put("reversalReason", Data.str(params, "reason")); }

    // ---- allocation ------------------------------------------------------------------------------------------------------------------------

    public Doc runBeforeSave(Doc d) {
        String p = Data.str(d.data(), "period");
        if (!p.matches("\\d{4}-(0[1-9]|1[0-2])")) throw new PlatformException.Invalid("The period must look like 2026-11.");
        return d;
    }

    public Doc cycleBeforeSave(Doc d) {
        String sender = Data.str(d.data(), "senderCostCentre");
        long weights = 0;
        List<String> errors = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String r = Data.str(l, "receiverCostCentre");
            if (r.equals(sender)) errors.add("Line " + i + ": the sender cannot receive its own costs.");
            if (!seen.add(r)) errors.add("Line " + i + ": receiver " + r + " appears twice.");
            String basis = Data.str(d.data(), "basis") == null ? "WEIGHT" : Data.str(d.data(), "basis");
            if (("WEIGHT".equals(basis) || "PERCENT".equals(basis)) && Data.lng(l, "weight") <= 0) errors.add("Line " + i + ": the share must be positive.");
            if ("FIXED".equals(basis) && Data.lng(l, "fixedAmount") <= 0) errors.add("Line " + i + ": the fixed amount must be positive.");
            if (!org.costCentreExists(r)) errors.add("Line " + i + ": cost centre " + r + " does not exist.");
            weights += Data.lng(l, "weight");
        }
        if (!org.costCentreExists(sender)) errors.add("Sender cost centre " + sender + " does not exist.");
        String basis = Data.str(d.data(), "basis") == null ? "WEIGHT" : Data.str(d.data(), "basis");
        if ("PERCENT".equals(basis) && weights != 10_000) errors.add("The shares add up to " + weights + " basis points; they must add up to 10000.");
        if ("STAT_KEY".equals(basis) && Data.str(d.data(), "statKey") == null) errors.add("Basis STAT_KEY needs a statistical key figure.");
        if (Data.str(d.data(), "additionalSenders") != null) for (String s2 : Data.str(d.data(), "additionalSenders").split(",")) {
            String x = s2.trim();
            if (x.isEmpty()) continue;
            if (x.equals(sender)) errors.add("Sender " + x + " is listed twice.");
            if (!org.costCentreExists(x)) errors.add("Sender cost centre " + x + " does not exist.");
            if (seen.contains(x)) errors.add("Cost centre " + x + " is both a sender and a receiver.");
        }
        if ("REPOSTING".equals(Data.str(d.data(), "method")) && (Data.str(d.data(), "elementFrom") == null || Data.str(d.data(), "elementTo") == null)) errors.add("A reposting cycle moves a chosen range of cost elements: give both the first and the last cost element.");
        if (Data.str(d.data(), "elementFrom") != null && Data.str(d.data(), "elementTo") != null && Data.str(d.data(), "elementFrom").compareTo(Data.str(d.data(), "elementTo")) > 0) errors.add("The cost element range is reversed.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("totalWeight", weights);
    }

    /** Moves the sender's net balance of the period to the receivers by weight (the last receiver takes the rounding remainder). Posts credit and debit actuals, no FI entry. */
    public Doc executeRun(Doc run, String actor) {
        String period = Data.str(run.data(), "period");
        Doc cycle = store().find(CoDocTypes.CYCLE, Data.str(run.data(), "cycle")).orElseThrow(() -> new PlatformException.Invalid("Allocation cycle not found."));
        if (!"ACTIVE".equals(cycle.status())) throw new PlatformException.Invalid("Allocation cycle " + cycle.number() + " is switched off.");
        for (Doc other : store().list(RecordStore.Query.of(CoDocTypes.RUN).status("EXECUTED").limit(2000)))
            if (!other.number().equals(run.number()) && cycle.number().equals(Data.str(other.data(), "cycle")) && period.equals(Data.str(other.data(), "period")) && run.companyCode().equals(other.companyCode()))
                throw new PlatformException.Conflict("Cycle " + cycle.number() + " was already executed for " + period + " (" + other.number() + "); reverse that run first.");
        String sender = Data.str(cycle.data(), "senderCostCentre");
        LocalDate from = LocalDate.parse(period + "-01"), to = from.withDayOfMonth(from.lengthOfMonth());
        long balance = 0;
        Map<String, Long> byElement = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(run.companyCode()).status("POSTED").data("costCentre", sender).limit(20000)))
            if (!a.docDate().isBefore(from) && !a.docDate().isAfter(to)) { balance += a.amount(); byElement.merge(Data.str(a.data(), "costElement"), a.amount(), Long::sum); }
        if (balance <= 0) throw new PlatformException.Invalid("Cost centre " + sender + " has no costs to allocate in " + period + " (balance " + balance + ").");
        List<Map<String, Object>> receivers = Data.lines(cycle.data());
        long totalWeight = Data.lng(cycle.data(), "totalWeight"), left = balance;
        String currency = org.companyCurrency(run.companyCode()).orElse("INR");
        LocalDate date = LocalDate.parse(Data.str(run.data(), "postingDate"));
        String source = "co:" + run.number();
        List<String> created = new ArrayList<>();
        if ("DISTRIBUTION".equals(Data.str(cycle.data(), "method"))) return distribute(run, cycle, sender, byElement, receivers, totalWeight, currency, date, source, actor);
        for (int i = 0; i < receivers.size(); i++) {
            long share = i == receivers.size() - 1 ? left : BigDecimal.valueOf(balance).multiply(BigDecimal.valueOf(Data.lng(receivers.get(i), "weight"))).divide(BigDecimal.valueOf(totalWeight), 0, RoundingMode.HALF_UP).longValueExact();
            left -= share;
            if (share != 0) created.add(insertActual(Data.str(receivers.get(i), "receiverCostCentre"), run.companyCode(), date, "ALLOCATION_IN", share, currency, source, "Allocation from " + sender + " (" + cycle.number() + ")", actor, null).number());
        }
        created.add(insertActual(sender, run.companyCode(), date, "ALLOCATION_OUT", -balance, currency, source, "Allocated by " + cycle.number() + " for " + period, actor, null).number());
        Map<String, Object> m = new LinkedHashMap<>(run.data()); m.put("allocated", balance); m.put("actuals", created);
        return run.withData(m).withAmount(balance);
    }

    /**
     * Distribution (CO-001): the sender's primary cost elements move to the receivers unchanged, each element split by the receivers' weights (the last receiver takes each element's rounding remainder),
     * so the receivers' reports still show what the cost is (salaries, rent, power) instead of one secondary element. Elements produced by earlier allocations (ALLOCATION_*) are not distributed;
     * an element whose net balance in the period is zero or negative is left where it is.
     */
    private Doc distribute(Doc run, Doc cycle, String sender, Map<String, Long> byElement, List<Map<String, Object>> receivers, long totalWeight, String currency, LocalDate date, String source, String actor) {
        List<String> created = new ArrayList<>();
        long moved = 0;
        for (Map.Entry<String, Long> e : byElement.entrySet()) {
            long amount = e.getValue();
            if (amount <= 0 || e.getKey() == null || e.getKey().startsWith("ALLOCATION_")) continue;
            long left = amount;
            for (int i = 0; i < receivers.size(); i++) {
                long share = i == receivers.size() - 1 ? left : BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(Data.lng(receivers.get(i), "weight"))).divide(BigDecimal.valueOf(totalWeight), 0, RoundingMode.HALF_UP).longValueExact();
                left -= share;
                if (share != 0) created.add(insertActual(Data.str(receivers.get(i), "receiverCostCentre"), run.companyCode(), date, e.getKey(), share, currency, source, "Distribution from " + sender + " (" + cycle.number() + ")", actor, null).number());
            }
            created.add(insertActual(sender, run.companyCode(), date, e.getKey(), -amount, currency, source, "Distributed by " + cycle.number() + " for " + Data.str(run.data(), "period"), actor, null).number());
            moved += amount;
        }
        if (moved == 0) throw new PlatformException.Invalid("Cost centre " + sender + " has no primary cost elements with a positive balance in " + Data.str(run.data(), "period") + " to distribute.");
        Map<String, Object> m = new LinkedHashMap<>(run.data()); m.put("allocated", moved); m.put("actuals", created); m.put("method", "DISTRIBUTION");
        return run.withData(m).withAmount(moved);
    }

    public Doc reverseRun(Doc run, String actor) {
        @SuppressWarnings("unchecked") List<Object> nums = run.data().get("actuals") instanceof List<?> l ? new ArrayList<>(l) : List.of();
        for (Object n : nums) {
            Doc a = store().find(CoDocTypes.ACTUAL, String.valueOf(n)).orElseThrow();
            store().update(new Doc(a.id(), a.kind(), a.number(), a.companyCode(), "REVERSED", a.partnerId(), a.docDate(), a.currency(), a.amount(), a.data(), a.createdBy(), a.createdAt(), actor, Instant.now(clock), a.version()));
        }
        return run;
    }

    // ---- standard cost estimate ----------------------------------------------------------------------------------------------------------------

    private BigDecimal bd(long v) { return BigDecimal.valueOf(v); }

    private record Cost(BigDecimal material, BigDecimal activity) { BigDecimal total() { return material.add(activity); } }

    /** Unit cost of one base unit of the material: through its own released BOM and routing when it has them, otherwise its stock price. */
    private Cost unitCost(String material, String plant, LocalDate on, int depth, List<Map<String, Object>> lines, List<String> problems) {
        if (depth > 12) { problems.add("Structure deeper than 12 levels at " + material + "; check for a cycle."); return new Cost(BigDecimal.ZERO, BigDecimal.ZERO); }
        Optional<PlmApi.BomView> bom = plm.releasedBom(material, plant, on);
        if (bom.isEmpty()) {
            long price = stock.unitPrice(material, plant);
            if (price <= 0) problems.add("No price for " + material + " in plant " + plant + " (no stock valuation or no stock yet) and no released BOM.");
            return new Cost(bd(price), BigDecimal.ZERO);
        }
        BigDecimal mat = BigDecimal.ZERO, act = BigDecimal.ZERO;
        BigDecimal base = bd(bom.get().baseQtyMilli());
        for (PlmApi.Component c : bom.get().components()) {
            BigDecimal qty = bd(c.qtyMilli()).multiply(BigDecimal.ONE.add(bd(c.scrapBp()).divide(bd(10000), 10, RoundingMode.HALF_UP))).divide(base, 10, RoundingMode.HALF_UP);   // component milli-units per milli-unit of product
            Cost cc = unitCost(c.material(), plant, on, depth + 1, depth == 0 ? lines : new ArrayList<>(), problems);
            BigDecimal m = qty.multiply(cc.material()), a = qty.multiply(cc.activity());
            mat = mat.add(m); act = act.add(a);
            if (depth == 0) lines.add(Data.mapOf("kind", "COMPONENT", "item", c.material(), "qtyPerUnit", qty.setScale(6, RoundingMode.HALF_UP).toPlainString(), "materialCost", m.setScale(0, RoundingMode.HALF_UP).longValue(), "activityCost", a.setScale(0, RoundingMode.HALF_UP).longValue()));
        }
        Optional<PlmApi.RoutingView> rt = plm.releasedRouting(material, plant, on);
        if (rt.isPresent()) for (PlmApi.Operation op : rt.get().operations()) {
            long rate = activityRatePerHour(op.costCentre());
            if (rate <= 0) problems.add("Cost centre " + op.costCentre() + " (work centre " + op.workCentre() + ", operation " + op.no() + " of " + material + ") has no activity price.");
            // minutes per base unit of the product: run + setup spread over the base quantity of the BOM (the costing lot size)
            BigDecimal minutes = bd(op.runMinutesMilli()).divide(bd(1000), 10, RoundingMode.HALF_UP).add(bd(op.setupMinutesMilli()).divide(bd(1000), 10, RoundingMode.HALF_UP).divide(base.divide(bd(1000), 10, RoundingMode.HALF_UP), 10, RoundingMode.HALF_UP));
            BigDecimal cost = minutes.divide(bd(60), 10, RoundingMode.HALF_UP).multiply(bd(rate));
            act = act.add(cost);
            if (depth == 0) lines.add(Data.mapOf("kind", "OPERATION", "item", op.no() + " " + op.description(), "costCentre", op.costCentre(), "minutesPerUnit", minutes.setScale(4, RoundingMode.HALF_UP).toPlainString(), "materialCost", 0L, "activityCost", cost.setScale(0, RoundingMode.HALF_UP).longValue()));
        }
        return new Cost(mat, act);
    }

    public Doc estimateBeforeSave(Doc d) {
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(true)) throw new PlatformException.Invalid("Cost estimates are in the company currency.");
        return d;
    }

    public Doc calculate(Doc d) {
        String material = Data.str(d.data(), "material"), plant = Data.str(d.data(), "plant");
        LocalDate on = LocalDate.parse(Data.str(d.data(), "costingDate"));
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        if (plm.releasedBom(material, plant, on).isEmpty()) throw new PlatformException.Invalid("Product " + material + " has no released BOM in plant " + plant + " on " + on + ".");
        Cost c = unitCost(material, plant, on, 0, lines, problems);
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems.stream().distinct().toList());
        long mat = c.material().setScale(0, RoundingMode.HALF_UP).longValue(), act = c.activity().setScale(0, RoundingMode.HALF_UP).longValue();
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("materialUnit", mat); m.put("activityUnit", act); m.put("totalUnit", mat + act); m.put("lines", lines); m.put("bom", plm.releasedBom(material, plant, on).get().number());
        plm.releasedRouting(material, plant, on).ifPresent(r -> m.put("routing", r.number()));
        return d.withData(m).withAmount(mat + act);
    }

    /** Release: the earlier released estimate of the same product and plant becomes obsolete. */
    public Doc releaseEstimate(Doc d, String actor) {
        for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.ESTIMATE).status("RELEASED").data("material", Data.str(d.data(), "material")).limit(200)))
            if (Data.str(d.data(), "plant").equals(Data.str(o.data(), "plant")) && !o.number().equals(d.number()))
                store().update(new Doc(o.id(), o.kind(), o.number(), o.companyCode(), "OBSOLETE", o.partnerId(), o.docDate(), o.currency(), o.amount(), o.data(), o.createdBy(), o.createdAt(), actor, Instant.now(clock), o.version()));
        return d;
    }

    /**
     * Costing run: one estimate per product that has a released BOM in the plant on the costing date, calculated and, when asked, released. Products whose calculation has problems (missing price, no activity
     * price) are listed with the reasons and get no estimate; the run never stops at the first failure. Same estimate documents and rules as one by one.
     */
    public Doc executeCostingRun(Doc run, String actor) {
        String plant = Data.str(run.data(), "plant"), company = run.companyCode();
        LocalDate on = LocalDate.parse(Data.str(run.data(), "costingDate"));
        boolean release = "YES".equals(Data.str(run.data(), "release"));
        List<Object> results = new ArrayList<>();
        int ok = 0, failed = 0;
        for (String material : plm.productsWithReleasedBom(plant, on)) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("material", material); h.put("companyCode", company); h.put("plant", plant); h.put("costingDate", on.toString()); h.put("currency", run.currency());
            Instant at = Instant.now(clock);
            Doc draft = new Doc(0, CoDocTypes.ESTIMATE, null, company, "DRAFT", null, on, run.currency(), 0, h, actor, at, actor, at, 0);
            Doc calc;
            try { calc = calculate(draft); }
            catch (PlatformException.Invalid e) { failed++; results.add(Data.mapOf("material", material, "status", "FAILED", "problems", String.join(" ", e.errors()))); continue; }
            String number = numbering.next("CO_" + CoDocTypes.ESTIMATE, "*", 0);
            Doc saved = store().insert(new Doc(0, CoDocTypes.ESTIMATE, number, company, release ? "RELEASED" : "CALCULATED", null, on, run.currency(), calc.amount(), calc.data(), actor, at, actor, at, 0));
            if (release) releaseEstimate(saved, actor);
            ok++;
            results.add(Data.mapOf("material", material, "status", release ? "RELEASED" : "CALCULATED", "estimate", number, "totalUnit", calc.amount()));
        }
        Map<String, Object> m = new LinkedHashMap<>(run.data()); m.put("results", results); m.put("costed", (long) ok); m.put("failed", (long) failed);
        return run.withData(m);
    }

    /**
     * CO-034: release, as a step of its own and by a person, the estimates a costing run calculated but did not release (run released = NO). Every estimate of the run that is still CALCULATED becomes the standard of its product
     * (the previous standard becomes obsolete), exactly as releasing it one by one; one that is no longer CALCULATED (released by hand, obsolete) is skipped and reported. A second call finds nothing left to release.
     */
    @SuppressWarnings("unchecked")
    public Doc releaseRunEstimates(Doc run, String actor) {
        List<Object> results = run.data().get("results") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        long released = 0, skipped = 0;
        List<Object> out = new ArrayList<>();
        for (Object o : results) {
            Map<String, Object> r = new LinkedHashMap<>((Map<String, Object>) o);
            if ("CALCULATED".equals(r.get("status")) && r.get("estimate") != null) {
                Doc est = store().find(CoDocTypes.ESTIMATE, String.valueOf(r.get("estimate"))).orElse(null);
                if (est != null && "CALCULATED".equals(est.status())) {
                    releaseEstimate(est, actor);
                    store().update(new Doc(est.id(), est.kind(), est.number(), est.companyCode(), "RELEASED", est.partnerId(), est.docDate(), est.currency(), est.amount(), est.data(), est.createdBy(), est.createdAt(), actor, Instant.now(clock), est.version()));
                    r.put("status", "RELEASED"); released++;
                } else { r.put("note", "not released here: the estimate is " + (est == null ? "missing" : est.status())); skipped++; }
            }
            out.add(r);
        }
        if (released == 0 && skipped == 0) throw new PlatformException.Invalid("This costing run has no calculated estimate left to release.");
        Map<String, Object> m = new LinkedHashMap<>(run.data()); m.put("results", out); m.put("releasedLater", Data.lng(run.data(), "releasedLater") + released); m.put("releasedBy", actor);
        return run.withData(m);
    }

    /** Actual unit cost per product from settled orders (material ledger style, per company and period) against the released standard that applied. */
    public Map<String, Object> actualCosts(String company, LocalDate from, LocalDate to) {
        Map<String, long[]> by = new TreeMap<>();   // qtyMilli, actualMaterial, actualActivity, standardMaterial, standardActivity, orders
        for (Doc d : store().list(RecordStore.Query.of(CoDocTypes.SETTLEMENT).company(company).limit(20000))) {
            if ((from != null && d.docDate().isBefore(from)) || (to != null && d.docDate().isAfter(to))) continue;
            long[] a = by.computeIfAbsent(Data.str(d.data(), "material"), k -> new long[6]);
            a[0] += Data.lng(d.data(), "qtyMilli"); a[1] += Data.lng(d.data(), "actualMaterial"); a[2] += Data.lng(d.data(), "actualActivity"); a[3] += Data.lng(d.data(), "standardMaterial"); a[4] += Data.lng(d.data(), "standardActivity"); a[5]++;
        }
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : by.entrySet()) {
            long[] a = e.getValue();
            long unitActual = a[0] == 0 ? 0 : bd(a[1] + a[2]).multiply(bd(1000)).divide(bd(a[0]), 0, RoundingMode.HALF_UP).longValue(), unitStd = a[0] == 0 ? 0 : bd(a[3] + a[4]).multiply(bd(1000)).divide(bd(a[0]), 0, RoundingMode.HALF_UP).longValue();
            long bp = unitStd == 0 ? 0 : bd(unitActual - unitStd).multiply(bd(10000)).divide(bd(unitStd), 0, RoundingMode.HALF_UP).longValue();
            rows.add(Data.mapOf("material", e.getKey(), "orders", a[5], "qtyMilli", a[0], "actualMaterial", a[1], "actualActivity", a[2], "standardMaterial", a[3], "standardActivity", a[4], "unitActual", unitActual, "unitStandard", unitStd, "differenceBp", bp));
        }
        return Data.mapOf("company", company, "rows", rows);
    }

    @Override
    public Optional<StandardCost> standardCost(String material, String plant, LocalDate on) {
        return store().list(RecordStore.Query.of(CoDocTypes.ESTIMATE).status("RELEASED").data("material", material).limit(200)).stream()
                .filter(e -> plant.equals(Data.str(e.data(), "plant")) && !LocalDate.parse(Data.str(e.data(), "costingDate")).isAfter(on)).max(Comparator.comparing(e -> Data.str(e.data(), "costingDate")))
                .map(e -> new StandardCost(e.number(), Data.lng(e.data(), "materialUnit"), Data.lng(e.data(), "activityUnit"), Data.lng(e.data(), "totalUnit")));
    }

    // ---- settlement and variances ----------------------------------------------------------------------------------------------------------------

    @Override
    public SettlementResult settleOrder(Settlement s, String actor) {
        Optional<StandardCost> std = standardCost(s.material(), s.plant(), s.date());
        long stdMat = std.map(x -> BigDecimal.valueOf(x.materialUnit()).multiply(bd(s.qtyMilli())).divide(bd(1000), 0, RoundingMode.HALF_UP).longValue()).orElse(s.actualMaterial());
        long stdAct = std.map(x -> BigDecimal.valueOf(x.activityUnit()).multiply(bd(s.qtyMilli())).divide(bd(1000), 0, RoundingMode.HALF_UP).longValue()).orElse(s.actualActivity());
        long matVar = s.actualMaterial() - stdMat, actVar = s.actualActivity() - stdAct;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("order", s.order()); m.put("companyCode", s.companyCode()); m.put("material", s.material()); m.put("plant", s.plant()); m.put("settlementDate", s.date().toString()); m.put("currency", s.currency());
        m.put("qtyMilli", s.qtyMilli()); m.put("actualMaterial", s.actualMaterial()); m.put("actualActivity", s.actualActivity()); m.put("standardMaterial", stdMat); m.put("standardActivity", stdAct);
        m.put("materialVariance", matVar); m.put("activityVariance", actVar); m.put("totalVariance", matVar + actVar); m.put("hadStandard", std.isPresent()); std.ifPresent(x -> m.put("estimate", x.estimate()));
        if (std.isPresent()) {
            Doc est = store().find(CoDocTypes.ESTIMATE, std.get().estimate()).orElse(null);
            if (est != null) {
                List<VarianceCategories.Routing> routing = new ArrayList<>();
                plm.releasedRouting(s.material(), s.plant(), s.date()).ifPresent(r -> r.operations().forEach(o -> routing.add(new VarianceCategories.Routing(o.costCentre(), o.setupMinutesMilli()))));
                long base = plm.releasedBom(s.material(), s.plant(), s.date()).map(PlmApi.BomView::baseQtyMilli).orElse(0L);
                Map<String, Object> cat = VarianceCategories.analyse(Data.lines(est.data()), s, matVar, actVar, routing, base);
                m.putAll(cat);
                m.put("categorised", !s.components().isEmpty() || !s.operations().isEmpty());
            }
        }
        Instant at = Instant.now(clock);
        Doc d = store().insert(new Doc(0, CoDocTypes.SETTLEMENT, numbering.next("CO_" + CoDocTypes.SETTLEMENT, "*", 0), s.companyCode(), "SETTLED", null, s.date(), s.currency(), matVar + actVar, m, actor, at, actor, at, 0));
        return new SettlementResult(d.number(), stdMat, stdAct, matVar, actVar, std.isPresent());
    }

    static final List<String> CATEGORY_KEYS = List.of("materialPrice", "materialQuantity", "materialUnattributed", "materialResidual", "activityRate", "activityEfficiency", "activityLotSize", "activityResidual");

    /** Variance analysis: settled orders in a date range, per product and in total. */
    public Map<String, Object> variances(String company, LocalDate from, LocalDate to, String material) {
        List<Object> rows = new ArrayList<>();
        long[] total = new long[3];
        Map<String, Long> cat = new LinkedHashMap<>();
        for (Doc d : store().list(RecordStore.Query.of(CoDocTypes.SETTLEMENT).company(company).limit(5000))) {
            if ((from != null && d.docDate().isBefore(from)) || (to != null && d.docDate().isAfter(to))) continue;
            if (material != null && !material.isBlank() && !material.equals(Data.str(d.data(), "material"))) continue;
            rows.add(Data.mapOf("settlement", d.number(), "order", Data.str(d.data(), "order"), "material", Data.str(d.data(), "material"), "date", d.docDate().toString(), "standardMaterial", Data.lng(d.data(), "standardMaterial"), "actualMaterial", Data.lng(d.data(), "actualMaterial"),
                    "materialVariance", Data.lng(d.data(), "materialVariance"), "standardActivity", Data.lng(d.data(), "standardActivity"), "actualActivity", Data.lng(d.data(), "actualActivity"), "activityVariance", Data.lng(d.data(), "activityVariance"), "hadStandard", Data.bool(d.data(), "hadStandard"),
                    "categorised", Data.bool(d.data(), "categorised"), "materialPrice", d.data().get("materialPrice") == null ? 0L : Data.lng(d.data(), "materialPrice"), "materialQuantity", d.data().get("materialQuantity") == null ? 0L : Data.lng(d.data(), "materialQuantity"),
                    "materialUnattributed", d.data().get("materialUnattributed") == null ? 0L : Data.lng(d.data(), "materialUnattributed"), "activityRate", d.data().get("activityRate") == null ? 0L : Data.lng(d.data(), "activityRate"),
                    "activityEfficiency", d.data().get("activityEfficiency") == null ? 0L : Data.lng(d.data(), "activityEfficiency"), "activityLotSize", d.data().get("activityLotSize") == null ? 0L : Data.lng(d.data(), "activityLotSize")));
            for (String k : CATEGORY_KEYS) if (d.data().get(k) != null) cat.merge(k, Data.lng(d.data(), k), Long::sum);
            total[0] += Data.lng(d.data(), "materialVariance"); total[1] += Data.lng(d.data(), "activityVariance"); total[2] += Data.lng(d.data(), "totalVariance");
        }
        return Data.mapOf("rows", rows, "materialVariance", total[0], "activityVariance", total[1], "totalVariance", total[2], "categories", cat);
    }
}
