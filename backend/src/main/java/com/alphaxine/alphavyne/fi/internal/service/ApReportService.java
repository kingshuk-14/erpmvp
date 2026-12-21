package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Wave A2 payables reports (A-1302): vendor ageing with MSME due dates, open vendor advances and payments on account, expense claim status. Read only; nothing is posted. */
@Service
public class ApReportService {
    private static final long[] BOUNDS = {30, 60, 90};
    private static final String[] LABELS = {"Not due", "1-30 days", "31-60 days", "61-90 days", "Over 90 days"};
    private final SubledgerService subledger;
    private final PayablesControls controls;
    private final PaymentTermsService terms;
    private final ConfigApi config;
    private final RecordStores stores;

    public ApReportService(SubledgerService subledger, PayablesControls controls, PaymentTermsService terms, ConfigApi config, RecordStores stores) {
        this.subledger = subledger; this.controls = controls; this.terms = terms; this.config = config; this.stores = stores;
    }

    private static int bucket(long over) {
        if (over <= 0) return 0;
        for (int k = 0; k < BOUNDS.length; k++) if (over <= BOUNDS[k]) return k + 1;
        return BOUNDS.length + 1;
    }

    /** Open vendor items with the payment-term due date, the MSME date, the effective due date and the days overdue; per vendor buckets in local currency. */
    public Map<String, Object> ageing(String company, LocalDate asOf, String vendor, boolean msmeOnly) {
        if (asOf == null) throw new PlatformException.Invalid("Give the key date (asOf).");
        long days = config.number(FiConfigKeys.PAYMENT_TERMS_DAYS, company);
        long cap = controls.msmeDays(company);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> perVendor = new LinkedHashMap<>();
        long overdueMsme = 0;
        for (OpenItem i : subledger.openItems(company, "AP", vendor == null || vendor.isBlank() ? null : vendor, true)) {
            String cls = controls.msmeClass(i.partnerId());
            if (msmeOnly && cls == null) continue;
            LocalDate termDue = terms == null ? i.itemDate().plusDays(days) : terms.due(company, "VENDOR", i, days);
            LocalDate msme = controls.msmeDue(company, i.partnerId(), i.itemDate()).orElse(null);
            LocalDate eff = msme != null && msme.isBefore(termDue) ? msme : termDue;
            boolean invoice = i.residualTxn() > 0;
            long over = invoice ? Math.max(0, ChronoUnit.DAYS.between(eff, asOf)) : 0;
            boolean msmeOver = invoice && msme != null && asOf.isAfter(msme);
            if (msmeOver) overdueMsme += i.residualLocal();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("vendor", i.partnerId()); r.put("document", i.entryNumber()); r.put("itemDate", i.itemDate().toString()); r.put("currency", i.currency()); r.put("residual", i.residualTxn()); r.put("residualLocal", i.residualLocal());
            r.put("termDueDate", termDue.toString()); r.put("msmeClass", cls); r.put("msmeDueDate", msme == null ? null : msme.toString()); r.put("dueDate", eff.toString()); r.put("daysOverdue", over);
            r.put("termExceedsMsmeLimit", msme != null && termDue.isAfter(msme)); r.put("msmeOverdue", msmeOver);
            rows.add(r);
            long[] v = perVendor.computeIfAbsent(i.partnerId(), k -> new long[LABELS.length + 2]);
            v[LABELS.length + 1] += i.residualLocal();
            if (!invoice) v[LABELS.length] += i.residualLocal(); else v[bucket(over)] += i.residualLocal();
        }
        List<Map<String, Object>> vendors = new ArrayList<>();
        long[] tot = new long[LABELS.length + 2];
        for (var e : perVendor.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("vendor", e.getKey()); m.put("msmeClass", controls.msmeClass(e.getKey()));
            for (int k = 0; k < LABELS.length; k++) m.put(LABELS[k], e.getValue()[k]);
            m.put("credits", e.getValue()[LABELS.length]); m.put("total", e.getValue()[LABELS.length + 1]);
            vendors.add(m);
            for (int k = 0; k < tot.length; k++) tot[k] += e.getValue()[k];
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("asOf", asOf.toString()); out.put("termsDays", days); out.put("msmeControlOn", controls.on(CFG_MSME, company)); out.put("msmeMaxDays", cap);
        out.put("msmeNote", controls.on(CFG_MSME, company) && cap <= 0 ? "The MSME control is on but " + CFG_MSME_DAYS + " is not set: no MSME due date is computed." : null);
        out.put("totalOutstanding", tot[LABELS.length + 1]); out.put("totalCredits", tot[LABELS.length]); out.put("msmeOverdueTotal", overdueMsme);
        out.put("vendors", vendors); out.put("items", rows);
        return out;
    }

    /** Open debit items on vendors: advances, payments on account, and credit memos not yet applied. */
    public Map<String, Object> advances(String company, LocalDate asOf, String vendor) {
        if (asOf == null) throw new PlatformException.Invalid("Give the key date (asOf).");
        Map<String, Doc> byFi = new LinkedHashMap<>();
        for (Doc p : stores.of("fi").list(RecordStore.Query.of(VENDOR_PAY).company(company).status("POSTED").limit(20000))) if (Data.str(p.data(), "fiNumber") != null) byFi.put(Data.str(p.data(), "fiNumber"), p);
        Map<String, Doc> memos = new LinkedHashMap<>();
        for (Doc p : stores.of("fi").list(RecordStore.Query.of(VENDOR_MEMO).company(company).status("POSTED").limit(20000))) if (Data.str(p.data(), "fiNumber") != null) memos.put(Data.str(p.data(), "fiNumber"), p);
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (OpenItem i : subledger.openItems(company, "AP", vendor == null || vendor.isBlank() ? null : vendor, true)) {
            if (i.residualTxn() >= 0) continue;
            Doc pay = byFi.get(i.entryNumber()), memo = memos.get(i.entryNumber());
            String kind = pay != null ? Data.str(pay.data(), "payKind") : memo != null ? "CREDIT_MEMO" : "OTHER";
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("vendor", i.partnerId()); r.put("document", i.entryNumber()); r.put("kind", kind); r.put("source", pay != null ? pay.number() : memo != null ? memo.number() : null);
            r.put("itemDate", i.itemDate().toString()); r.put("ageDays", Math.max(0, ChronoUnit.DAYS.between(i.itemDate(), asOf))); r.put("currency", i.currency()); r.put("amount", -i.amountTxn()); r.put("open", -i.residualTxn()); r.put("openLocal", -i.residualLocal());
            rows.add(r);
            total += -i.residualLocal();
        }
        return Data.mapOf("companyCode", company, "asOf", asOf.toString(), "totalOpenLocal", total, "items", rows);
    }

    /** Expense claims by status, with who and which postings. */
    public Map<String, Object> claims(String company, LocalDate from, LocalDate to, String employee, String status) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> by = new LinkedHashMap<>();
        for (Doc c : stores.of("fi").list(RecordStore.Query.of(EXPENSE_CLAIM).company(company).limit(50000))) {
            if (from != null && c.docDate().isBefore(from)) continue;
            if (to != null && c.docDate().isAfter(to)) continue;
            if (employee != null && !employee.isBlank() && !employee.equals(Data.str(c.data(), "employee"))) continue;
            if (status != null && !status.isBlank() && !status.equals(c.status())) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("claim", c.number()); r.put("employee", Data.str(c.data(), "employee")); r.put("claimDate", c.docDate().toString()); r.put("status", c.status()); r.put("amount", c.amount()); r.put("purpose", Data.str(c.data(), "purpose"));
            r.put("approvedBy", Data.str(c.data(), "approvedBy")); r.put("bookingDocument", Data.str(c.data(), "fiNumber")); r.put("reimbursementDocument", Data.str(c.data(), "payFiNumber")); r.put("paymentReference", Data.str(c.data(), "paymentReference"));
            rows.add(r);
            long[] t = by.computeIfAbsent(c.status(), k -> new long[2]);
            t[0]++; t[1] += c.amount();
        }
        rows.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("claim"))));
        List<Map<String, Object>> summary = new ArrayList<>();
        by.forEach((k, v) -> summary.add(Data.mapOf("status", k, "claims", v[0], "amount", v[1])));
        return Data.mapOf("companyCode", company, "byStatus", summary, "claims", rows);
    }
}
