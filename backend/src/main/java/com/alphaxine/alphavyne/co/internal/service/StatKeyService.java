package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** CO-014: statistical key figure values per cost centre and period (headcount, area, seats), posted by document, and their use as an allocation basis. */
@Service
public class StatKeyService {
    private final RecordStores stores;
    private final OrgDirectory org;

    public StatKeyService(RecordStores stores, OrgDirectory org) { this.stores = stores; this.org = org; }

    private RecordStore store() { return stores.of("co"); }

    /** Validation of a values document before it is saved. */
    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        try { YearMonth.parse(Data.str(d.data(), "period")); } catch (DateTimeParseException | NullPointerException e) { errors.add("The period must look like 2026-11."); }
        Set<String> seen = new HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String cc = Data.str(l, "costCentre");
            if (!org.costCentreExists(cc)) errors.add("Line " + i + ": cost centre " + cc + " does not exist.");
            if (!seen.add(cc)) errors.add("Line " + i + ": cost centre " + cc + " appears twice.");
            if (Data.lng(l, "value") < 0) errors.add("Line " + i + ": the value cannot be negative.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Posting makes the values count. One cost centre can have only one posted value per key and period: a second document would double it. */
    public Doc post(Doc d) {
        String key = Data.str(d.data(), "statKey"), period = Data.str(d.data(), "period");
        Set<String> mine = new HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) mine.add(Data.str(l, "costCentre"));
        for (Doc o : store().list(RecordStore.Query.of(CoA1.STAT_VALUES).company(d.companyCode()).status("POSTED").data("period", period).limit(2000))) {
            if (o.number().equals(d.number()) || !key.equals(Data.str(o.data(), "statKey"))) continue;
            for (Map<String, Object> l : Data.lines(o.data())) if (mine.contains(Data.str(l, "costCentre"))) throw new PlatformException.Conflict("Cost centre " + Data.str(l, "costCentre") + " already has a posted value for " + key + " in " + period + " (" + o.number() + "); reverse that document first.");
        }
        return d;
    }

    /** The posted value of the key for the cost centre and period, or empty when none was posted. */
    public java.util.OptionalLong value(String company, String period, String statKey, String costCentre) {
        for (Doc o : store().list(RecordStore.Query.of(CoA1.STAT_VALUES).company(company).status("POSTED").data("period", period).limit(2000)))
            if (statKey.equals(Data.str(o.data(), "statKey"))) for (Map<String, Object> l : Data.lines(o.data())) if (costCentre.equals(Data.str(l, "costCentre"))) return java.util.OptionalLong.of(Data.lng(l, "value"));
        return java.util.OptionalLong.empty();
    }
}
