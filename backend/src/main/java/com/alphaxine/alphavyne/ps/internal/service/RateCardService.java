package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

/**
 * Billing rate cards (A-1301): the bill rate of an hour by consultant, project, customer and role, effective-dated, in one currency. The most specific active row wins (consultant 8, project 4,
 * customer 2, role 1: a row's score is the sum of what it names); two rows with the best score are ambiguous and the hour is NOT priced (no guess). A row in another currency than the plan is never converted.
 */
@Service
public class RateCardService {
    public enum Status { OK, NO_RATE, AMBIGUOUS, CURRENCY_MISMATCH }

    public record Resolved(Status status, Long ratePerHour, String card) {}

    private final RecordStores stores;

    public RateCardService(RecordStores stores) { this.stores = stores; }

    static boolean covers(Map<String, Object> d, LocalDate on) {
        String from = Data.str(d, "validFrom"), to = Data.str(d, "validTo");
        return from != null && !on.isBefore(LocalDate.parse(from)) && (to == null || !on.isAfter(LocalDate.parse(to)));
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    public Resolved resolve(String employee, String grade, String customer, String project, String currency, LocalDate on) {
        int best = -1, tied = 0; Doc bestDoc = null; boolean otherCurrency = false;
        for (Doc r : stores.of("ps").list(RecordStore.Query.of("ref." + PsRevenue.RATE_CARD).status("ACTIVE").limit(100_000))) {
            Map<String, Object> d = r.data();
            if (!covers(d, on)) continue;
            String c = Data.str(d, "consultant"), g = Data.str(d, "grade"), cu = Data.str(d, "customer"), p = Data.str(d, "project");
            if (!blank(c) && !c.equals(employee)) continue;
            if (!blank(g) && !g.equals(grade)) continue;
            if (!blank(cu) && !cu.equals(customer)) continue;
            if (!blank(p) && !p.equals(project)) continue;
            if (!currency.equals(Data.str(d, "currency"))) { otherCurrency = true; continue; }
            int score = (blank(c) ? 0 : 8) + (blank(p) ? 0 : 4) + (blank(cu) ? 0 : 2) + (blank(g) ? 0 : 1);
            if (score > best) { best = score; tied = 1; bestDoc = r; } else if (score == best) tied++;
        }
        if (bestDoc == null) return new Resolved(otherCurrency ? Status.CURRENCY_MISMATCH : Status.NO_RATE, null, null);
        if (tied > 1) return new Resolved(Status.AMBIGUOUS, null, null);
        return new Resolved(Status.OK, Data.lng(bestDoc.data(), "ratePerHour"), bestDoc.number());
    }

    /** Rules of a rate row: names a role or a consultant, a sensible validity, a positive rate, and no overlap with an equally specific active row. */
    @Component
    public static class Validator implements RefValidator {
        private final RecordStores stores;

        public Validator(RecordStores stores) { this.stores = stores; }

        @Override public String module() { return "ps"; }

        @Override public String kind() { return PsRevenue.RATE_CARD; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            if (blank(Data.str(d, "grade")) && blank(Data.str(d, "consultant"))) e.add("Name a role (grade) or a consultant.");
            if (Data.lng(d, "ratePerHour") <= 0) e.add("The rate per hour must be greater than zero.");
            String from = Data.str(d, "validFrom"), to = Data.str(d, "validTo");
            if (from != null && to != null && LocalDate.parse(to).isBefore(LocalDate.parse(from))) e.add("Valid to is before valid from.");
            if (cx.active() && from != null && e.isEmpty()) {
                LocalDate f = LocalDate.parse(from), t = to == null ? LocalDate.MAX : LocalDate.parse(to);
                for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsRevenue.RATE_CARD).status("ACTIVE").limit(100_000))) {
                    if (o.number().equals(cx.code())) continue;
                    Map<String, Object> x = o.data();
                    boolean same = String.valueOf(Data.str(x, "grade")).equals(String.valueOf(Data.str(d, "grade"))) && String.valueOf(Data.str(x, "consultant")).equals(String.valueOf(Data.str(d, "consultant")))
                            && String.valueOf(Data.str(x, "customer")).equals(String.valueOf(Data.str(d, "customer"))) && String.valueOf(Data.str(x, "project")).equals(String.valueOf(Data.str(d, "project")))
                            && String.valueOf(Data.str(x, "currency")).equals(String.valueOf(Data.str(d, "currency")));
                    if (!same) continue;
                    LocalDate of = LocalDate.parse(Data.str(x, "validFrom")), ot = Data.str(x, "validTo") == null ? LocalDate.MAX : LocalDate.parse(Data.str(x, "validTo"));
                    if (!f.isAfter(ot) && !of.isAfter(t)) e.add("Rate card " + o.number() + " covers the same role, consultant, customer, project and currency in an overlapping period.");
                }
            }
            return e;
        }
    }
}
