package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Payment run for vendor invoices (FI-AP): the proposal collects, per vendor, every open item when at least one invoice is due (invoice date plus the
 * configured payment term is on or before the "pay up to" date); credit memos and payments on account of that vendor are netted. Posting books the
 * payment (VENDOR_PAYMENT event: payable against bank) and clears the invoices against it. Foreign-currency vendors are skipped with a reason (a
 * payment would create an exchange difference, which clearing does not post yet). No bank file is produced (approval A-14).
 */
@Service
public class PaymentRunService {
    public static final String SOURCE_PAY = "FI_PAYRUN";
    private final SubledgerService subledger;
    private final PostingApi posting;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final RecordStores stores;
    private final TdsPayableService tdsPayable;   // null in environments without TDS: the run then behaves exactly as before

    public PaymentRunService(SubledgerService subledger, PostingApi posting, ConfigApi config, OrgDirectory org, RecordStores stores) { this(subledger, posting, config, org, stores, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public PaymentRunService(SubledgerService subledger, PostingApi posting, ConfigApi config, OrgDirectory org, RecordStores stores, TdsPayableService tdsPayable) {
        this.tdsPayable = tdsPayable;
        this.stores = stores;
        this.subledger = subledger;
        this.posting = posting;
        this.config = config;
        this.org = org;
    }

    Doc beforeSave(Doc d) {
        String company = d.companyCode();
        if (org.companyCurrency(company).isEmpty()) throw new PlatformException.Invalid("Company code " + company + " is not set up.");
        LocalDate due = LocalDate.parse(Data.str(d.data(), "dueUntil")), pay = LocalDate.parse(Data.str(d.data(), "postingDate"));
        if (pay.isBefore(due.minusYears(1))) throw new PlatformException.Invalid("The payment date is more than a year before the due date; check the dates.");
        return d.withCurrency(org.companyCurrency(company).orElseThrow());   // approval chains are selected by amount and currency
    }

    Doc onTransition(Doc run, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "propose" -> propose(run, by);
            case "exclude" -> exclude(run, Data.str(params, "vendor"));
            case "post" -> post(run, by);
            case "reverse" -> reverse(run, Data.str(params, "reason"), by);
            default -> run;
        };
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> payments(Doc run) {
        Object o = run.data().get("payments");
        return o instanceof List<?> l ? (List<Map<String, Object>>) l : new ArrayList<>();
    }

    private Doc propose(Doc run, Principal by) {
        String company = run.companyCode();
        String local = org.companyCurrency(company).orElseThrow();
        LocalDate dueUntil = LocalDate.parse(Data.str(run.data(), "dueUntil"));
        long terms = config.number(FiConfigKeys.PAYMENT_TERMS_DAYS, company);
        String only = Data.str(run.data(), "vendor");
        long minimum = config.number(FiConfigKeys.MIN_PAYMENT, company);
        Map<String, String> blocked = blocks();
        Map<String, String> blockedInvoices = invoiceBlocks();
        Map<String, List<OpenItem>> groups = new LinkedHashMap<>();
        List<Map<String, Object>> payments = new ArrayList<>(), skipped = new ArrayList<>();
        for (OpenItem i : subledger.openItems(company, "AP", only == null || only.isBlank() ? null : only, true)) {
            if (i.residualTxn() > 0 && blockedInvoices.containsKey(blockKey(i))) { skipped.add(skip(i, i.residualTxn(), "invoice " + i.entryNumber() + " payment block: " + blockedInvoices.get(blockKey(i)))); continue; }
            groups.computeIfAbsent(i.partnerId() + "|" + i.currency(), k -> new ArrayList<>()).add(i);
        }
        long total = 0;
        for (List<OpenItem> items : groups.values()) {
            OpenItem f = items.get(0);
            List<OpenItem> dueInvoices = items.stream().filter(i -> i.residualTxn() > 0 && !i.itemDate().plusDays(terms).isAfter(dueUntil)).toList();
            if (dueInvoices.isEmpty()) continue;
            long net = items.stream().mapToLong(OpenItem::residualTxn).sum();
            if (blocked.containsKey(f.partnerId())) { skipped.add(skip(f, net, "payment block: " + blocked.get(f.partnerId()))); continue; }
            if (!f.currency().equals(local)) { skipped.add(skip(f, net, "foreign-currency payments are not supported yet (exchange difference on clearing)")); continue; }
            if (net <= 0) { skipped.add(skip(f, net, "credit memos and payments on account exceed the invoices")); continue; }
            if (net < minimum) { skipped.add(skip(f, net, "below the minimum payment amount " + minimum + " (fi.ap.min_payment_amount)")); continue; }
            long tdsPreview = 0;
            String tdsCode = null;
            if (tdsPayable != null && tdsPayable.enabled(company)) {
                TdsPayableService.Preview pv = tdsPayable.preview(company, f.partnerId(), items, LocalDate.parse(Data.str(run.data(), "postingDate")));
                if (pv.refused()) {
                    String exc = tdsPayable.raise(company, f.partnerId(), LocalDate.parse(Data.str(run.data(), "postingDate")), f.currency(), run.number(), pv.reason(), by);
                    skipped.add(skip(f, net, "TDS refused (exception " + exc + "): " + pv.reason()));
                    continue;
                }
                tdsPreview = pv.tdsMinor(); tdsCode = pv.applicable() ? pv.code() : null;
            }
            long oldest = 0;
            for (OpenItem i : dueInvoices) oldest = Math.max(oldest, java.time.temporal.ChronoUnit.DAYS.between(i.itemDate().plusDays(terms), dueUntil));
            payments.add(Data.mapOf("vendor", f.partnerId(), "currency", f.currency(), "amount", net, "items", items.stream().map(i -> (Object) i.id()).toList(), "invoices", (long) dueInvoices.size(), "daysOverdue", oldest, "tds", tdsPreview, "tdsCode", tdsCode, "bank", net - tdsPreview));
            total += net;
        }
        if (payments.isEmpty()) throw new PlatformException.Invalid("Nothing to pay: no vendor invoice of company " + company + " is due on or before " + dueUntil + " (payment term " + terms + " days)."
                + (skipped.isEmpty() ? "" : " Skipped: " + skipped.size() + " vendor(s), see the reasons after the proposal."));
        return run.put("payments", payments).put("skipped", skipped).put("termsDays", terms).withAmount(total);
    }

    /** Active payment blocks by vendor number (Admin Console, Vendor payment blocks): vendor to reason. */
    private Map<String, String> blocks() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Doc b : stores.of("fi").list(RecordStore.Query.of("ref." + FiDocTypes.VENDOR_BLOCK).limit(1000)))
            if ("ACTIVE".equals(b.status())) out.put(b.number(), Data.str(b.data(), "reason") == null ? "payment block" : Data.str(b.data(), "reason"));
        return out;
    }

    /** Reference codes cannot hold '/', so the accounting document number JV/26-27/000002 is blocked as JV-26-27-000002. */
    private static String blockKey(OpenItem i) { return i.entryNumber().replace('/', '-'); }

    /** Active invoice payment blocks by accounting document number: invoice to reason. */
    private Map<String, String> invoiceBlocks() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Doc b : stores.of("fi").list(RecordStore.Query.of("ref." + FiDocTypes.INVOICE_BLOCK).limit(5000)))
            if ("ACTIVE".equals(b.status())) out.put(b.number(), Data.str(b.data(), "reason") == null ? "payment block" : Data.str(b.data(), "reason"));
        return out;
    }

    private static Map<String, Object> skip(OpenItem f, long net, String why) { return Data.mapOf("vendor", f.partnerId(), "currency", f.currency(), "amount", net, "reason", why); }

    private Doc exclude(Doc run, String vendor) {
        List<Map<String, Object>> keep = new ArrayList<>();
        long total = 0;
        boolean found = false;
        for (Map<String, Object> p : payments(run)) {
            if (Data.str(p, "vendor").equals(vendor)) { found = true; continue; }
            keep.add(p); total += Data.lng(p, "amount");
        }
        if (!found) throw new PlatformException.Invalid("Vendor " + vendor + " is not in this proposal.");
        if (keep.isEmpty()) throw new PlatformException.Invalid("That is the last vendor; cancel the run instead.");
        return run.put("payments", keep).withAmount(total);
    }

    private Doc post(Doc run, Principal by) {
        String company = run.companyCode();
        LocalDate date = LocalDate.parse(Data.str(run.data(), "postingDate"));
        List<Map<String, Object>> done = new ArrayList<>();
        long total = 0;
        Map<String, String> blocked = blocks();
        for (Map<String, Object> p : payments(run)) {
            if (blocked.containsKey(Data.str(p, "vendor"))) throw new PlatformException.Conflict("Vendor " + Data.str(p, "vendor") + " was blocked for payment (" + blocked.get(Data.str(p, "vendor")) + ") after the proposal; exclude the vendor or lift the block.");
        }
        Map<String, String> blockedInvoices = invoiceBlocks();
        for (Map<String, Object> p : payments(run)) {
            for (Object o : (List<?>) p.get("items")) {
                long id = ((Number) o).longValue();
                for (OpenItem it : subledger.openItems(company, "AP", Data.str(p, "vendor"), true))
                    if (it.id() == id && it.residualTxn() > 0 && blockedInvoices.containsKey(blockKey(it)))
                        throw new PlatformException.Conflict("Invoice " + it.entryNumber() + " was blocked for payment (" + blockedInvoices.get(blockKey(it)) + ") after the proposal; exclude the vendor or lift the block.");
            }
        }
        for (Map<String, Object> p : payments(run)) {
            String vendor = Data.str(p, "vendor");
            List<Long> ids = new ArrayList<>();
            for (Object o : (List<?>) p.get("items")) ids.add(((Number) o).longValue());
            // The proposal must still be true: every item open and the net unchanged (an invoice paid or reversed meanwhile changes it).
            List<OpenItem> current = subledger.openItems(company, "AP", vendor, true);
            long net = 0;
            List<Long> still = new ArrayList<>();
            for (OpenItem i : current) if (ids.contains(i.id())) { net += i.residualTxn(); still.add(i.id()); }
            if (still.size() != ids.size() || net != Data.lng(p, "amount")) throw new PlatformException.Conflict("The open items of vendor " + vendor + " changed since the proposal; propose again.");
            List<OpenItem> itemsNow = current.stream().filter(i -> ids.contains(i.id())).toList();
            PostingResult r;
            long tds = 0;
            String tdsEntry = null;
            Map<String, Object> tdsPosition = Map.of();
            boolean withTds = tdsPayable != null && tdsPayable.enabled(company);
            if (withTds) {
                TdsPayableService.Paid paid = tdsPayable.pay(run.number(), company, vendor, itemsNow, net, date, Data.str(p, "currency"), Data.lng(p, "tds"), by);
                r = paid.result(); tds = paid.tdsMinor(); tdsEntry = paid.entry(); tdsPosition = paid.position();
            } else {
                r = posting.post(new PostingRequest(BusinessEvents.VENDOR_PAYMENT, company, date, Data.str(p, "currency"), "fi", SOURCE_PAY, run.number() + "/" + vendor, vendor,
                        "Payment run " + run.number(), run.number(), Map.of(), List.of(new PostingRequest.Item("AMOUNT", net)), List.of(), by.username()));
            }
            Long payItem = null;
            for (OpenItem i : subledger.openItems(company, "AP", vendor, true)) if (i.entryNumber().equals(r.documentNumber())) payItem = i.id();
            if (payItem == null) throw new PlatformException.Conflict("The payment " + r.documentNumber() + " produced no open item; check the VENDOR_PAYMENT determination (payable account must be the AP reconciliation account).");
            List<Long> all = new ArrayList<>(ids);
            all.add(payItem);
            List<Object> before = new ArrayList<>();
            if (withTds) for (OpenItem i : subledger.openItems(company, "AP", vendor, true)) if (all.contains(i.id())) before.add(Data.mapOf("item", i.id(), "residualTxn", i.residualTxn(), "residualLocal", i.residualLocal()));
            com.alphaxine.alphavyne.fi.internal.domain.Clearing cleared = subledger.clear(company, all, "Payment run " + run.number(), by.username());
            Map<String, Object> rec = Data.mapOf("vendor", vendor, "amount", net, "fiDocument", r.documentId(), "fiNumber", r.documentNumber(), "cleared", (long) ids.size());
            if (withTds) { rec.put("tdsMinor", tds); rec.put("bankMinor", net - tds); rec.put("tdsEntry", tdsEntry); rec.put("tdsPosition", tdsPosition); rec.put("clearingId", cleared.id()); rec.put("before", before); }
            done.add(rec);
            total += net;
        }
        return run.put("paid", done).put("totalPaid", total).put("note", "Payments are booked and the invoices cleared. No bank file is generated (approval A-14).");
    }

    /** Reverses a posted run payment by payment (newest first): clearing, payment posting and withholding. Part of the TDS payable feature: switched on with fi.tds.payable_enabled. */
    @SuppressWarnings("unchecked")
    private Doc reverse(Doc run, String reason, Principal by) {
        String company = run.companyCode();
        if (tdsPayable == null || !tdsPayable.enabled(company)) throw new PlatformException.Conflict("Reversing a payment run is part of the TDS payable feature and is switched off for company code " + company + " (fi.tds.payable_enabled).");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("A reason is required to reverse a payment run.");
        Object o = run.data().get("paid");
        List<Map<String, Object>> paid = o instanceof List<?> l ? (List<Map<String, Object>>) l : new ArrayList<>();
        if (paid.isEmpty()) throw new PlatformException.Conflict("The run has no posted payments.");
        for (int k = paid.size() - 1; k >= 0; k--) tdsPayable.reversePayment(run.number(), company, paid.get(k), reason, by);
        return run.put("reversedBy", by.username()).put("reverseReason", reason.trim());
    }
}
