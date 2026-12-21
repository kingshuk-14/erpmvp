package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Receivables / payables ageing: open items by days past due (item date plus the configured payment term) in buckets (default 30/60/90). Items not yet due
 * are "not due"; credits (payments on account, credit memos) are shown separately and are never netted into a bucket. Local currency only.
 */
@Service
public class AgingService {
    private final SubledgerService subledger;
    private final ConfigApi config;

    private final PaymentTermsService termsService;

    public AgingService(SubledgerService subledger, ConfigApi config) { this(subledger, config, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public AgingService(SubledgerService subledger, ConfigApi config, PaymentTermsService termsService) { this.subledger = subledger; this.config = config; this.termsService = termsService; }

    public Map<String, Object> aging(String company, String type, LocalDate asOf, List<Integer> bounds) {
        if (!"AR".equals(type) && !"AP".equals(type)) throw new PlatformException.Invalid("Ageing is available for AR and AP.");
        if (asOf == null) throw new PlatformException.Invalid("Give the key date (asOf).");
        List<Integer> b = bounds == null || bounds.isEmpty() ? List.of(30, 60, 90) : bounds;
        for (int i = 0; i < b.size(); i++) if (b.get(i) <= 0 || (i > 0 && b.get(i) <= b.get(i - 1))) throw new PlatformException.Invalid("Bucket limits must be positive and increasing, for example 30,60,90.");
        long terms = config.number("AR".equals(type) ? FiConfigKeys.AR_TERMS_DAYS : FiConfigKeys.PAYMENT_TERMS_DAYS, company);
        List<String> labels = new ArrayList<>();
        labels.add("Not due");
        for (int i = 0; i < b.size(); i++) labels.add((i == 0 ? 1 : b.get(i - 1) + 1) + "-" + b.get(i) + " days");
        labels.add("Over " + b.get(b.size() - 1) + " days");
        Map<String, long[]> rows = new LinkedHashMap<>();
        for (OpenItem i : subledger.openItems(company, type, null, true)) {
            long[] r = rows.computeIfAbsent(i.partnerId(), k -> new long[labels.size() + 2]);   // buckets..., credits, total
            long amount = i.residualLocal();
            r[labels.size() + 1] += amount;
            if (amount <= 0) { r[labels.size()] += amount; continue; }
            long over = ChronoUnit.DAYS.between(termsService == null ? i.itemDate().plusDays(terms) : termsService.due(company, "AR".equals(type) ? "CUSTOMER" : "VENDOR", i, terms), asOf);
            int bucket = over <= 0 ? 0 : b.size() + 1;
            if (over > 0) for (int k = 0; k < b.size(); k++) if (over <= b.get(k)) { bucket = k + 1; break; }
            r[bucket] += amount;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        long[] totals = new long[labels.size() + 2];
        for (var e : rows.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("partner", e.getKey());
            m.put("buckets", java.util.Arrays.stream(e.getValue(), 0, labels.size()).boxed().toList());
            m.put("credits", e.getValue()[labels.size()]);
            m.put("total", e.getValue()[labels.size() + 1]);
            out.add(m);
            for (int k = 0; k < totals.length; k++) totals[k] += e.getValue()[k];
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("companyCode", company); res.put("type", type); res.put("asOf", asOf.toString()); res.put("termsDays", terms); res.put("labels", labels);
        res.put("rows", out);
        res.put("totalBuckets", java.util.Arrays.stream(totals, 0, labels.size()).boxed().toList());
        res.put("totalCredits", totals[labels.size()]); res.put("total", totals[labels.size() + 1]);
        return res;
    }
}
