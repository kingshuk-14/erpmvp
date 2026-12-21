package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.SdB1;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Credit risk classes (SD-044, FI-086): what the class of a customer's credit profile adds to the order check. The class caps the limit, asks for a review every so many months and holds orders while the
 * oldest open invoice is too far past due. Everything is data of the class (no number ships); a profile that names a class that is missing or inactive is held (fail closed). Only used while
 * {@code sd.credit.risk_rules_enabled} is on.
 */
public class SdCreditRules {
    private static final String TERMS_DAYS = "fi.ar.payment_terms_days";
    private final RecordStores stores;
    private final ConfigApi config;
    private final ReceivablesApi receivables;
    private final Clock clock;

    public SdCreditRules(RecordStores stores, ConfigApi config, ReceivablesApi receivables, Clock clock) { this.stores = stores; this.config = config; this.receivables = receivables; this.clock = clock; }

    public boolean enabled(String company) { return config.bool(SdB1.CFG_CREDIT_RULES, company); }

    /** The limit that applies: the profile's limit, capped by its class. */
    public long effectiveLimit(Doc profile, Doc cls) {
        long limit = Data.lng(profile.data(), "limit"), cap = cls == null ? 0 : Data.lng(cls.data(), "maxLimit");
        return cap > 0 ? Math.min(limit, cap) : limit;
    }

    private Doc riskClass(Doc profile) {
        String code = Data.str(profile.data(), "riskClass");
        return code == null ? null : stores.of("sd").find("ref." + SdB1.CREDIT_RISK_CLASS, code).orElse(null);
    }

    /** Reasons this customer's orders are held by the class rules (empty = none). {@code exposure} is the exposure including the order being confirmed. */
    public List<String> reasons(String company, String customer, Doc profile, long exposure) {
        List<String> out = new ArrayList<>();
        String code = Data.str(profile.data(), "riskClass");
        if (code == null) return out;
        Doc cls = riskClass(profile);
        if (cls == null || !"ACTIVE".equals(cls.status())) { out.add("Credit risk class " + code + " is not an active class."); return out; }
        long eff = effectiveLimit(profile, cls), limit = Data.lng(profile.data(), "limit");
        if (eff < limit && exposure > eff) out.add("Exposure " + exposure + " is over the limit " + eff + " that credit risk class " + code + " allows (the profile says " + limit + ").");
        LocalDate today = LocalDate.now(clock);
        long months = cls.data().get("reviewMonths") == null ? 0 : Data.lng(cls.data(), "reviewMonths");
        if (months > 0) {
            String rev = Data.str(profile.data(), "reviewedOn");
            if (rev == null) out.add("The credit of this customer has never been reviewed (class " + code + " needs a review every " + months + " months).");
            else if (LocalDate.parse(rev).plusMonths(months).isBefore(today)) out.add("The credit review of " + rev + " is overdue (class " + code + " needs one every " + months + " months).");
        }
        long maxOver = cls.data().get("maxOverdueDays") == null ? 0 : Data.lng(cls.data(), "maxOverdueDays");
        if (maxOver > 0) {
            long terms = config.number(TERMS_DAYS, company);
            for (ReceivablesApi.Receivable r : receivables.open(company, customer)) {
                if (r.residual() <= 0) continue;
                long over = ChronoUnit.DAYS.between(r.itemDate().plusDays(terms), today);
                if (over > maxOver) { out.add("Invoice " + r.entryNumber() + " is " + over + " days past due; class " + code + " holds orders after " + maxOver + " days."); break; }
            }
        }
        return out;
    }

    /** Credit reviews due on a date: profiles whose class asks for a review that is missing or older than the class allows. */
    public List<Map<String, Object>> reviewsDue(LocalDate asOf) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc p : stores.of("sd").list(RecordStore.Query.of("ref." + SdDocTypes.CREDIT_PROFILE).status("ACTIVE").limit(50000))) {
            Doc cls = riskClass(p);
            if (cls == null || !"ACTIVE".equals(cls.status())) continue;
            long months = cls.data().get("reviewMonths") == null ? 0 : Data.lng(cls.data(), "reviewMonths");
            if (months <= 0) continue;
            String rev = Data.str(p.data(), "reviewedOn");
            LocalDate due = rev == null ? null : LocalDate.parse(rev).plusMonths(months);
            if (due != null && !due.isBefore(asOf)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("customer", p.number()); m.put("riskClass", cls.number()); m.put("limit", Data.lng(p.data(), "limit")); m.put("reviewedOn", rev == null ? "never" : rev); m.put("dueOn", due == null ? "now" : due.toString());
            m.put("daysLate", due == null ? null : ChronoUnit.DAYS.between(due, asOf));
            rows.add(m);
        }
        rows.sort(Comparator.<Map<String, Object>, String>comparing(r -> String.valueOf(r.get("dueOn"))).thenComparing(r -> (String) r.get("customer")));
        return rows;
    }
}
