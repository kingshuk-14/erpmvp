package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.PayablesApi;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Read side of the vendor sub-ledger for Materials (MM-084) and the supplier portal (SRC-047), through {@link PayablesApi}. Nothing is written. */
@Service
public class PayablesService implements PayablesApi {
    private final SubledgerService subledger;
    private final CompanyService companies;
    private final PaymentTermsService terms;
    private final ConfigApi config;

    public PayablesService(SubledgerService subledger, CompanyService companies, PaymentTermsService terms, ConfigApi config) {
        this.subledger = subledger; this.companies = companies; this.terms = terms; this.config = config;
    }

    @Override
    public List<VendorInvoice> invoices(String company, String vendor, boolean includeCleared) {
        List<String> codes = new ArrayList<>();
        if (company == null || company.isBlank()) for (Company c : companies.companies()) codes.add(c.code()); else codes.add(company);
        List<VendorInvoice> out = new ArrayList<>();
        for (String code : codes) {
            List<OpenItem> all = subledger.openItems(code, "AP", vendor, false);
            long days = config.number(FiConfigKeys.PAYMENT_TERMS_DAYS, code);
            Map<Long, List<OpenItem>> byClearing = new TreeMap<>();
            for (OpenItem i : all) if (i.clearingId() != null) byClearing.computeIfAbsent(i.clearingId(), k -> new ArrayList<>()).add(i);
            for (OpenItem i : all) {
                if (i.amountTxn() <= 0) continue;
                boolean open = i.residualTxn() > 0;
                if (!open && !includeCleared) continue;
                LocalDate due = terms == null ? i.itemDate().plusDays(days) : terms.due(code, "VENDOR", i, days);
                LocalDate paidOn = null;
                String payRef = null;
                if (!open && i.clearingId() != null) {
                    OpenItem pay = byClearing.getOrDefault(i.clearingId(), List.of()).stream().filter(x -> x.amountTxn() < 0).max(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).orElse(null);
                    if (pay != null) {
                        paidOn = pay.itemDate();
                        payRef = subledger.entryReference(code, pay.entryNumber()).filter(s -> !s.isBlank()).orElse(pay.entryNumber());
                    }
                }
                String ref = subledger.entryReference(code, i.entryNumber()).filter(s -> !s.isBlank()).orElse(i.entryNumber());
                out.add(new VendorInvoice(code, i.partnerId(), i.entryNumber(), ref, i.itemDate(), due, i.currency(), i.amountTxn(), Math.max(0, i.residualTxn()), paidOn, payRef));
            }
        }
        out.sort(Comparator.comparing(VendorInvoice::invoiceDate).thenComparing(VendorInvoice::entryNumber));
        return out;
    }
}
