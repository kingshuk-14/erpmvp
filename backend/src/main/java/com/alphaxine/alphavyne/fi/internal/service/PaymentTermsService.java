package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * FI-055: payment terms per vendor and customer. With {@code fi.terms.master_enabled} OFF (default) every due date is the item date plus the single company-wide number of days,
 * exactly as before. With it ON the term assigned to the partner (VENDOR_FI / CUSTOMER_FI reference record) decides: net days from the baseline date (the item date, or the end of its month);
 * a partner without a term keeps the company-wide days. Cash discount tiers are recorded on the term but never applied (approval A-1000).
 */
@Service
public class PaymentTermsService {
    /** One instalment: days from the baseline and share in basis points. */
    public record Instalment(long days, long bp) {}

    public record Term(String code, String name, long netDays, String baseline, List<Instalment> instalments) {
        public LocalDate baselineOf(LocalDate itemDate) { return "MONTH_END".equals(baseline) ? itemDate.withDayOfMonth(itemDate.lengthOfMonth()) : itemDate; }

        public LocalDate due(LocalDate itemDate) { return baselineOf(itemDate).plusDays(netDays); }

        public List<LocalDate> instalmentDates(LocalDate itemDate) {
            List<LocalDate> out = new ArrayList<>();
            for (Instalment i : instalments) out.add(baselineOf(itemDate).plusDays(i.days()));
            return out;
        }
    }

    private final RecordStores stores;
    private final ConfigApi config;

    public PaymentTermsService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    public boolean enabled(String company) { return config.bool(FiA1.CFG_TERMS_MASTER, company); }

    /** The active term assigned to the partner, or empty (switch off, no assignment, or the term is switched off). */
    public Optional<Term> termOf(String company, String role, String partner) {
        if (!enabled(company) || partner == null) return Optional.empty();
        String kind = "CUSTOMER".equals(role) ? FiA1.CUSTOMER_FI : FiA1.VENDOR_FI;
        Optional<Doc> fi = stores.of("fi").find("ref." + kind, partner.toUpperCase(java.util.Locale.ROOT));
        if (fi.isEmpty() || !"ACTIVE".equals(fi.get().status())) return Optional.empty();
        String code = Data.str(fi.get().data(), "paymentTerm");
        if (code == null) return Optional.empty();
        return stores.of("fi").find("ref." + FiA1.PAYMENT_TERM, code).filter(t -> "ACTIVE".equals(t.status())).map(PaymentTermsService::term);
    }

    public static Term term(Doc t) {
        return new Term(t.number(), Data.str(t.data(), "name"), Data.lng(t.data(), "netDays"), Data.str(t.data(), "baseline") == null ? "ITEM_DATE" : Data.str(t.data(), "baseline"), parseInstalments(Data.str(t.data(), "instalments")));
    }

    /** "30:5000,60:5000" to instalments; a malformed text gives an empty list (the validator refuses it on save). */
    public static List<Instalment> parseInstalments(String text) {
        List<Instalment> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        try {
            for (String p : text.split(",")) {
                String[] x = p.trim().split(":");
                if (x.length != 2) return List.of();
                out.add(new Instalment(Long.parseLong(x[0].trim()), Long.parseLong(x[1].trim())));
            }
        } catch (NumberFormatException e) { return List.of(); }
        return out;
    }

    /** Due date of an open item: the partner's term when the master is on, else the item date plus {@code globalDays}. */
    public LocalDate due(String company, String role, OpenItem item, long globalDays) {
        return termOf(company, role, item.partnerId()).map(t -> t.due(item.itemDate())).orElseGet(() -> item.itemDate().plusDays(globalDays));
    }

    /** True if the partner's term pays in instalments (the payment run skips such invoices, see PaymentRunService). */
    public boolean hasInstalments(String company, String role, String partner) { return termOf(company, role, partner).map(t -> !t.instalments().isEmpty()).orElse(false); }

    /** Due schedule of the open items of a company and sub-ledger (AP or AR), optionally of one partner: each item with its due date, term and instalment dates. */
    public List<java.util.Map<String, Object>> schedule(String company, String type, String partner, java.util.List<OpenItem> items, long globalDays, LocalDate asOf) {
        String role = "AR".equals(type) ? "CUSTOMER" : "VENDOR";
        List<java.util.Map<String, Object>> out = new ArrayList<>();
        for (OpenItem i : items) {
            if (partner != null && !partner.isBlank() && !partner.equals(i.partnerId())) continue;
            Optional<Term> t = termOf(company, role, i.partnerId());
            LocalDate due = t.map(x -> x.due(i.itemDate())).orElseGet(() -> i.itemDate().plusDays(globalDays));
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("partner", i.partnerId()); m.put("document", i.entryNumber()); m.put("itemDate", i.itemDate().toString()); m.put("residual", i.residualTxn()); m.put("currency", i.currency());
            m.put("term", t.map(Term::code).orElse(null)); m.put("source", t.isPresent() ? "TERM" : "COMPANY_DEFAULT"); m.put("dueDate", due.toString());
            m.put("daysOverdue", Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(due, asOf)));
            m.put("instalmentDates", t.map(x -> x.instalmentDates(i.itemDate()).stream().map(LocalDate::toString).toList()).orElse(List.of()));
            out.add(m);
        }
        return out;
    }
}
