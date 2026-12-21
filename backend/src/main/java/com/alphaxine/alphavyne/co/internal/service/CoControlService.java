package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Controls on cost-centre postings (CO-005, CO-008, CO-010, CO-029). Every control sits behind a configuration switch that is off by default; with all switches off nothing here changes a posting.
 * A control that cannot decide (a missing master record, an unreadable date) refuses: it fails closed.
 */
@Service
public class CoControlService {
    private final RecordStores stores;
    private final ConfigApi config;

    private com.alphaxine.alphavyne.fi.api.PeriodStatusQuery fiPeriods;

    public CoControlService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    @org.springframework.beans.factory.annotation.Autowired
    public CoControlService(RecordStores stores, ConfigApi config, com.alphaxine.alphavyne.fi.api.PeriodStatusQuery fiPeriods) { this(stores, config); this.fiPeriods = fiPeriods; }

    /** Wires the Finance period query (tests; Spring uses the constructor). */
    public void followFi(com.alphaxine.alphavyne.fi.api.PeriodStatusQuery q) { this.fiPeriods = q; }

    private RecordStore store() { return stores.of("co"); }

    private boolean on(String key) { return config.bool(key, "*"); }

    Optional<Doc> ref(String kind, String code) { return code == null ? Optional.empty() : store().find("ref." + kind, code.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())); }

    static boolean valid(Map<String, Object> d, LocalDate on) {
        String from = Data.str(d, "validFrom"), to = Data.str(d, "validTo");
        return (from == null || !on.isBefore(LocalDate.parse(from))) && (to == null || !on.isAfter(LocalDate.parse(to)));
    }

    /** CO-005: with co.period.lock_enabled a posting into a locked period of the version is refused. */
    public void guardPeriod(String company, LocalDate date, String version) {
        if (on(com.alphaxine.alphavyne.co.api.CoW1.CFG_FOLLOW_FI) && "ACTUAL".equals(version)) {
            if (date == null) throw new PlatformException.Invalid("The posting date is missing, so the Finance period cannot be checked.");
            if (fiPeriods == null) throw new PlatformException.Invalid("Controlling is set to follow the Finance period (" + com.alphaxine.alphavyne.co.api.CoW1.CFG_FOLLOW_FI + ") but the ledger period query is not available.");
            if (fiPeriods.isClosed(company, date)) throw new PlatformException.Invalid("The Finance period of " + date + " is closed (or does not exist) for company " + company + ", so Controlling does not post into it. Reopen the period in Finance first.");
        }
        if (!on(CoA1.CFG_PERIOD_LOCK)) return;
        if (date == null) throw new PlatformException.Invalid("The posting date is missing, so the Controlling period cannot be checked.");
        if (isLocked(company, YearMonth.from(date), version))
            throw new PlatformException.Invalid("Controlling period " + YearMonth.from(date) + " is locked for " + version + " in company " + company + ". Reopen it under Controlling period locks (deactivate the lock) before posting.");
    }

    public boolean isLocked(String company, YearMonth period, String version) {
        return store().list(RecordStore.Query.of("ref." + CoA1.PERIOD_LOCK).status("ACTIVE").data("period", period.toString()).limit(500)).stream()
                .anyMatch(d -> company.equals(Data.str(d.data(), "companyCode")) && version.equals(Data.str(d.data(), "version")));
    }

    /** CO-008 and CO-010 for a posting that someone chose the cost element of (a manual actual or a booking from another module); allocations create their own secondary elements and skip it. */
    public void guardDirect(String costCentre, LocalDate date, String costElement) {
        if (on(CoA1.CFG_COST_ELEMENT)) {
            Doc e = ref(CoA1.COST_ELEMENT, costElement).orElseThrow(() -> new PlatformException.Invalid("Cost element " + costElement + " is not defined (or is inactive) in the cost element master. Add it under Controlling, Cost elements."));
            if (!"PRIMARY".equals(Data.str(e.data(), "category"))) throw new PlatformException.Invalid("Cost element " + costElement + " is a secondary element (" + Data.str(e.data(), "category") + "): it is created by allocations, activity booking and settlement, not by a direct posting.");
            if (!valid(e.data(), date)) throw new PlatformException.Invalid("Cost element " + costElement + " is not valid on " + date + ".");
        }
        if (on(CoA1.CFG_CC_MASTER)) {
            Doc cc = ref(CoDocTypes.CC_ASSIGNMENT, costCentre).orElseThrow(() -> new PlatformException.Invalid("Cost centre " + costCentre + " has no master record (Controlling, Cost centre master)."));
            if (!valid(cc.data(), date)) throw new PlatformException.Invalid("Cost centre " + costCentre + " is not valid on " + date + " (its master record is valid " + Data.str(cc.data(), "validFrom") + " to " + (Data.str(cc.data(), "validTo") == null ? "open" : Data.str(cc.data(), "validTo")) + ").");
            if ("YES".equals(Data.str(cc.data(), "lockActual"))) throw new PlatformException.Invalid("Cost centre " + costCentre + " is locked for primary actual postings.");
        }
    }

    /** CO-010: with co.costcentre.enforce_master a cost centre locked for planning takes no plan lines. */
    public void guardPlanCostCentre(String costCentre) {
        if (!on(CoA1.CFG_CC_MASTER)) return;
        Doc cc = ref(CoDocTypes.CC_ASSIGNMENT, costCentre).orElseThrow(() -> new PlatformException.Invalid("Cost centre " + costCentre + " has no master record (Controlling, Cost centre master)."));
        if ("YES".equals(Data.str(cc.data(), "lockPlan"))) throw new PlatformException.Invalid("Cost centre " + costCentre + " is locked for planning.");
    }

    /** CO-029: the profit centre of a posting. With co.profitcentre.derive off it is the profit centre of the cost-centre assignment, exactly as before. */
    public String profitCentre(String costCentre, String internalOrder, LocalDate date, String assigned) {
        if (!on(CoA1.CFG_PC_DERIVE)) return assigned;
        String pc = rule("ORDER", internalOrder, date);
        if (pc == null) pc = rule("COST_CENTRE", costCentre, date);
        if (pc == null) pc = assigned;
        if (pc == null || pc.isBlank()) pc = config.string(CoA1.CFG_PC_DUMMY, "*");
        if (pc == null || pc.isBlank()) throw new PlatformException.Invalid("No profit centre could be derived for cost centre " + costCentre + " and none is configured as the dummy profit centre (" + CoA1.CFG_PC_DUMMY + ").");
        String code = pc.trim().toUpperCase();
        Doc attr = ref(CoA1.PC_ATTR, code).orElseThrow(() -> new PlatformException.Invalid("Profit centre " + code + " is not defined (or is inactive) in the profit centre master."));
        if (!valid(attr.data(), date)) throw new PlatformException.Invalid("Profit centre " + code + " is not valid on " + date + ".");
        return code;
    }

    String rule(String type, String id, LocalDate date) {
        if (id == null || id.isBlank()) return null;
        for (Doc r : store().list(RecordStore.Query.of("ref." + CoA1.PC_ASSIGNMENT).status("ACTIVE").data("objectId", id).limit(200)))
            if (type.equals(Data.str(r.data(), "objectType")) && valid(r.data(), date)) return Data.str(r.data(), "profitCentre");
        return null;
    }

    /** What the profit-centre rules say about one object on a date (the resolve endpoint): the profit centre, the rule it came from and the segment. */
    public Map<String, Object> resolve(String type, String id, LocalDate date) {
        if (type == null || id == null || date == null) throw new PlatformException.Invalid("Give the object type, the object and the date.");
        String t = type.trim().toUpperCase();
        String pc = rule(t, id, date);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("objectType", t); m.put("object", id); m.put("date", date.toString());
        if (pc == null && "COST_CENTRE".equals(t)) pc = ref(CoDocTypes.CC_ASSIGNMENT, id).map(d -> Data.str(d.data(), "profitCentre")).orElse(null);
        m.put("profitCentre", pc);
        m.put("source", pc == null ? "NONE" : rule(t, id, date) != null ? "RULE" : "COST_CENTRE_ASSIGNMENT");
        String seg = pc == null ? null : ref(CoA1.PC_ATTR, pc).map(d -> Data.str(d.data(), "segment")).orElse(null);
        m.put("segment", seg);
        m.put("usedDummy", false);
        return m;
    }
}
