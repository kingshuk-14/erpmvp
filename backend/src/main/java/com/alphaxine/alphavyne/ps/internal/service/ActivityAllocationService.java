package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.ActivityPriceApi;
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Allocation of service cost centre activity (PS-025, CO-019) and of overhead (CO-049) to projects. ACTIVITY: hours in thousandths of an hour at the price of the activity type on the posting date
 * ({@link ActivityPriceApi}, fail closed). OVERHEAD: a surcharge rate (reference kind PS_OVERHEAD_RATE, valid on the posting date) on the base amount of the line, or when the base is blank on the project cost
 * already booked on the element in the period, excluding earlier overhead and activity allocations so a surcharge is never charged on a surcharge. Each line becomes an ordinary project cost booking (same rules:
 * released project, leaf element, status, stage gates, availability control, budget block; a booking that would be blocked fails the whole allocation) and the sender cost centre is credited the total in Controlling.
 * The ledger is not touched: this is management accounting, like labour cost (whether it should be absorbed into the ledger is approval A-1403). Reversal reverses every booking, the credit and the consumption record.
 */
@Service
public class ActivityAllocationService {
    public static final String ELEMENT = "ACTIVITY_ALLOCATION";
    private final RecordStores stores;
    private final ProjectService projects;
    private final NumberingApi numbering;
    private final ActivityPriceApi prices;
    private final CostingApi costing;
    private final ConfigApi config;

    public ActivityAllocationService(RecordStores stores, ProjectService projects, NumberingApi numbering, ActivityPriceApi prices, CostingApi costing, ConfigApi config) {
        this.stores = stores; this.projects = projects; this.numbering = numbering; this.prices = prices; this.costing = costing; this.config = config;
    }

    private RecordStore store() { return stores.of("ps"); }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        boolean activity = "ACTIVITY".equals(Data.str(d.data(), "allocKind"));
        if (activity && Data.str(d.data(), "activityType") == null) errors.add("An ACTIVITY allocation needs the activity type.");
        if (!activity && Data.str(d.data(), "overheadRate") == null) errors.add("An OVERHEAD allocation needs the overhead rate.");
        if (!d.data().getOrDefault("period", "").toString().matches("\\d{4}-(0[1-9]|1[0-2])")) errors.add("The period looks like 2026-11.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Enter at least one receiver line.");
        int row = 0;
        for (Map<String, Object> l : lines) {
            row++;
            Doc prj = store().find(PsDocTypes.PROJECT, Data.str(l, "project")).orElse(null);
            if (prj == null) { errors.add("Line " + row + ": project " + Data.str(l, "project") + " does not exist."); continue; }
            if (!prj.companyCode().equals(d.companyCode())) errors.add("Line " + row + ": the project belongs to company code " + prj.companyCode() + ".");
            Map<String, Object> el = Data.lines(prj.data()).stream().filter(x -> Data.str(l, "wbs") != null && Data.str(l, "wbs").equals(Data.str(x, "wbs"))).findFirst().orElse(null);
            if (el == null) errors.add("Line " + row + ": WBS element " + Data.str(l, "wbs") + " is not in project " + prj.number() + ".");
            else if (!Data.bool(el, "leaf")) errors.add("Line " + row + ": WBS element " + Data.str(l, "wbs") + " has children; allocate to a leaf.");
            if (activity && Data.lng(l, "hoursMilli") <= 0) errors.add("Line " + row + ": the hours must be above zero.");
            if (!activity && l.get("baseAmount") != null && Data.lng(l, "baseAmount") < 0) errors.add("Line " + row + ": the base amount must not be negative.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private long projectBase(String project, String wbs, String period) {
        long s = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(200000)))
            if ("POSTED".equals(c.status()) && wbs.equals(Data.str(c.data(), "wbs")) && c.docDate().toString().startsWith(period) && !ELEMENT.equals(Data.str(c.data(), "costElement")) && Data.str(c.data(), "allocation") == null) s += c.amount();
        return s;
    }

    private Doc book(Doc alloc, String project, String wbs, long amount, String element, String text, Principal by) {
        Map<String, Object> data = new LinkedHashMap<>();
        LocalDate date = alloc.docDate();
        data.put("project", project); data.put("wbs", wbs); data.put("companyCode", alloc.companyCode()); data.put("postingDate", date.toString()); data.put("amount", amount); data.put("currency", alloc.currency());
        data.put("costElement", element); data.put("description", text); data.put("allocation", alloc.number());
        Instant now = Instant.now();
        Doc probe = new Doc(0, PsDocTypes.COST, null, alloc.companyCode(), "POSTED", null, date, alloc.currency(), amount, data, by.username(), now, by.username(), now, 0);
        projects.requireWrite(project, by);
        Doc checked = projects.costBeforeSave(probe, by);
        if (!"POSTED".equals(checked.status())) throw new PlatformException.Invalid("The allocation would exceed the budget or availability limit of WBS element " + wbs + " of project " + project + "; release budget first.");
        Doc saved = store().insert(new Doc(0, PsDocTypes.COST, numbering.next("PS_" + PsDocTypes.COST, "*", 0), checked.companyCode(), "POSTED", null, checked.docDate(), checked.currency(), checked.amount(), checked.data(), by.username(), now, by.username(), now, 0));
        projects.costPosted(saved, by.username());
        return saved;
    }

    public Doc execute(Doc d, Principal by) {
        if (!config.bool(PsB1.CFG_ALLOC, d.companyCode())) throw new PlatformException.Conflict("Allocation to projects is switched off (configuration ps.alloc.enabled).");
        boolean activity = "ACTIVITY".equals(Data.str(d.data(), "allocKind"));
        String sender = Data.str(d.data(), "senderCostCentre"), period = Data.str(d.data(), "period");
        long perHour = 0, rateBp = 0; String element = ELEMENT, priceRow = null;
        if (activity) {
            ActivityPriceApi.Price p = prices.price(d.companyCode(), sender, Data.str(d.data(), "activityType"), d.docDate());
            perHour = p.perHourMinor(); priceRow = p.version();
        } else {
            if (!config.bool(PsB1.CFG_ALLOC_OVERHEAD, d.companyCode())) throw new PlatformException.Conflict("Overhead allocation is switched off (configuration ps.alloc.overhead_enabled).");
            Doc r = store().find("ref." + PsB1.OVERHEAD_RATE, Data.str(d.data(), "overheadRate").toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.Invalid("Overhead rate " + Data.str(d.data(), "overheadRate") + " does not exist or is switched off."));
            LocalDate from = LocalDate.parse(Data.str(r.data(), "validFrom")), to = Data.str(r.data(), "validTo") == null ? null : LocalDate.parse(Data.str(r.data(), "validTo"));
            if (d.docDate().isBefore(from) || (to != null && d.docDate().isAfter(to))) throw new PlatformException.Invalid("Overhead rate " + r.number() + " is not valid on " + d.docDate() + ".");
            rateBp = Data.lng(r.data(), "rateBp"); element = Data.str(r.data(), "costElement"); priceRow = r.number();
            if (rateBp <= 0) throw new PlatformException.Invalid("Overhead rate " + r.number() + " has no rate.");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String prj = Data.str(l, "project"), wbs = Data.str(l, "wbs");
            long amount;
            if (activity) amount = CostRateApi.value(Data.lng(l, "hoursMilli"), perHour);
            else {
                long base = l.get("baseAmount") != null && Data.lng(l, "baseAmount") > 0 ? Data.lng(l, "baseAmount") : projectBase(prj, wbs, period);
                amount = BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(rateBp)).divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP).longValueExact();
                l = new LinkedHashMap<>(l); l.put("baseAmount", base);
            }
            if (amount <= 0) throw new PlatformException.Invalid("The allocation to " + prj + "/" + wbs + " comes to zero; remove the line.");
            Doc c = book(d, prj, wbs, amount, element, (activity ? "Activity " + Data.str(d.data(), "activityType") : "Overhead " + Data.str(d.data(), "overheadRate")) + " from " + sender + " " + period, by);
            Map<String, Object> nl = new LinkedHashMap<>(l);
            nl.put("amount", amount); nl.put("costBooking", c.number());
            out.add(nl);
            total += amount;
            if (activity) prices.recordConsumption(new ActivityPriceApi.Consumption(d.companyCode(), sender, Data.str(d.data(), "activityType"), d.docDate(), Data.lng(l, "hoursMilli"), amount, d.currency(), d.number(), prj + "/" + wbs), by.username());
        }
        costing.record(new CostingApi.Actual(sender, d.companyCode(), d.docDate(), element, -total, d.currency(), d.number(), "Allocation to projects " + period), by.username());
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", out); m.put("total", total); m.put("priceRow", priceRow); if (activity) m.put("pricePerHour", perHour); else m.put("rateBp", rateBp); m.put("executedBy", by.username());
        return d.withData(m).withAmount(total);
    }

    public Doc reverse(Doc d, Principal by) {
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            Doc c = store().find(PsDocTypes.COST, Data.str(l, "costBooking")).orElseThrow(() -> new PlatformException.Invalid("Cost booking " + Data.str(l, "costBooking") + " of the allocation is missing."));
            if ("POSTED".equals(c.status())) { projects.costReversed(c, by.username()); store().update(c.withStatus("REVERSED").put("reversedBy", by.username())); }
            total += Data.lng(l, "amount");
        }
        String element = "ACTIVITY".equals(Data.str(d.data(), "allocKind")) ? ELEMENT : Data.str(store().find("ref." + PsB1.OVERHEAD_RATE, Data.str(d.data(), "overheadRate").toUpperCase(java.util.Locale.ROOT)).map(Doc::data).orElse(Map.of()), "costElement");
        costing.record(new CostingApi.Actual(Data.str(d.data(), "senderCostCentre"), d.companyCode(), d.docDate(), element == null ? ELEMENT : element, total, d.currency(), d.number(), "Reversal of allocation " + d.number()), by.username());
        if ("ACTIVITY".equals(Data.str(d.data(), "allocKind"))) prices.reverseConsumption(d.number(), by.username());
        return d;
    }
}
