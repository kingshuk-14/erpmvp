package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Resolves the cost rate of a grade from the reference kind COST_RATE (Admin Console, Controlling, Cost rates): active rows of the grade (case-insensitive) that are valid on the work date and
 * apply to the company. Two matching rows are an error naming both, never a pick; no matching row is an empty result. Read only.
 */
@Service
public class CostRateService implements CostRateApi {
    private final RecordStores stores;

    public CostRateService(RecordStores stores) { this.stores = stores; }

    private static LocalDate date(Doc r, String field) {
        String s = Data.str(r.data(), field);
        return s == null ? null : LocalDate.parse(s);
    }

    @Override
    public Optional<Rate> rate(String companyCode, String grade, LocalDate on) {
        if (grade == null || grade.isBlank()) return Optional.empty();
        if (on == null) throw new PlatformException.Invalid("A date is required to select the cost rate.");
        String g = grade.trim();
        List<Doc> hits = new ArrayList<>();
        for (Doc r : stores.of("co").list(RecordStore.Query.of("ref." + CoDocTypes.COST_RATE).status("ACTIVE").limit(10_000))) {
            if (!g.equalsIgnoreCase(Data.str(r.data(), "grade"))) continue;
            String c = Data.str(r.data(), "companyCode");
            if (c != null && !c.equals(companyCode)) continue;
            LocalDate from = date(r, "validFrom"), to = date(r, "validTo");
            if ((from != null && on.isBefore(from)) || (to != null && on.isAfter(to))) continue;
            hits.add(r);
        }
        if (hits.isEmpty()) return Optional.empty();
        if (hits.size() > 1) {
            hits.sort(java.util.Comparator.comparing(Doc::number));
            throw new PlatformException.Invalid("Cost rates " + hits.get(0).number() + " and " + hits.get(1).number() + " both cover grade " + g + " on " + on + (companyCode == null ? "" : " for company " + companyCode) + "; end one of them (Admin Console, Controlling, Cost rates) so exactly one applies.");
        }
        Doc r = hits.get(0);
        return Optional.of(new Rate(r.number(), Data.str(r.data(), "grade"), Data.lng(r.data(), "costPerHour"), r.data().get("billPerHour") == null ? null : Data.lng(r.data(), "billPerHour"), Data.str(r.data(), "currency"), date(r, "validFrom"), date(r, "validTo")));
    }
}
