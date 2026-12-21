package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Ar;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Customer advances as special G/L items (FI-089) and the payroll journal (FI-159). An advance is posted to its own receivable reconciliation account (key ADVANCE_RECON of the CUSTOMER_ADVANCE event) so that it is
 * a customer credit item of the sub-ledger but sits apart from trade receivables; tax on the advance is a separate pair of lines (payable vs clearing) that the invoice later sets off. Application to invoices
 * uses the ordinary open-item clearing. Nothing here knows an account number or a tax rate.
 */
@Component
public class FiW3ArService {
    private final PostingApi posting;
    private final SubledgerService subledger;
    private final ConfigApi config;

    public FiW3ArService(PostingApi posting, SubledgerService subledger, ConfigApi config) { this.posting = posting; this.subledger = subledger; this.config = config; }

    private void on(String key, String company, String what) { if (!config.bool(key, company)) throw new PlatformException.Conflict(what + " is switched off (" + key + ")."); }

    // ---- customer advance -------------------------------------------------------------------------------------------------------

    Doc beforeSaveAdvance(Doc d) {
        long amount = d.amount(), tax = Data.lng(d.data(), "taxAmount");
        if (amount <= 0) throw new PlatformException.Invalid("The advance must be more than zero.");
        if (tax < 0 || tax >= amount) throw new PlatformException.Invalid("The tax on the advance must be zero or more and less than the amount.");
        return d;
    }

    Doc onAdvance(Doc d, String action, Map<String, Object> params, Principal by) {
        on(FiW3Ar.CFG_ADVANCE, d.companyCode(), "Customer advances");
        return switch (action) {
            case "post" -> postAdvance(d, by);
            case "apply" -> applyAdvance(d, Data.str(params, "documents"), by);
            case "taxadjust" -> adjustTax(d, params, by);
            case "refund" -> refund(d, params, by);
            default -> throw new PlatformException.Invalid("Unknown action " + action);
        };
    }

    private Doc postAdvance(Doc d, Principal by) {
        beforeSaveAdvance(d);
        String customer = Data.str(d.data(), "customer");
        long gross = d.amount(), tax = Data.lng(d.data(), "taxAmount");
        List<PostingRequest.Item> items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", gross)));
        if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
        PostingResult r = posting.post(new PostingRequest(FiW3Ar.EV_ADVANCE, d.companyCode(), d.docDate(), d.currency(), "fi", "FI_ADVANCE", d.number(), customer, "Customer advance " + d.number(),
                Data.str(d.data(), "bankReference"), Map.of(), items, List.of(), by.username()));
        Long item = null;
        for (OpenItem i : subledger.openItems(d.companyCode(), "AR", customer, true)) if (i.entryNumber().equals(r.documentNumber())) item = i.id();
        if (item == null) throw new PlatformException.Conflict("The advance " + r.documentNumber() + " produced no customer open item: the ADVANCE_RECON key of CUSTOMER_ADVANCE must resolve to a receivable reconciliation account.");
        return d.put("fiNumber", r.documentNumber()).put("fiDocument", r.documentId()).put("advanceItem", item).put("unapplied", gross).put("taxOutstanding", tax).put("refunded", 0L).put("applications", new ArrayList<>());
    }

    private Doc applyAdvance(Doc d, String documents, Principal by) {
        String company = d.companyCode(), customer = Data.str(d.data(), "customer");
        long itemId = Data.lng(d.data(), "advanceItem");
        List<OpenItem> open = subledger.openItems(company, "AR", customer, true);
        OpenItem adv = open.stream().filter(i -> i.id() == itemId).findFirst().orElseThrow(() -> new PlatformException.Conflict("Nothing left to apply: the advance's open item is cleared."));
        if (documents == null || documents.isBlank()) throw new PlatformException.Invalid("List the invoices to apply the advance to.");
        List<Long> ids = new ArrayList<>(List.of(itemId));
        List<String> chosen = new ArrayList<>();
        for (String no : documents.split(",")) {
            String n = no.trim();
            if (n.isEmpty()) continue;
            OpenItem it = open.stream().filter(i -> i.entryNumber().equals(n) && i.id() != itemId && i.residualTxn() > 0).findFirst()
                    .orElseThrow(() -> new PlatformException.Invalid("FI document " + n + " is not an open invoice of customer " + customer + "."));
            ids.add(it.id()); chosen.add(n);
        }
        if (chosen.isEmpty()) throw new PlatformException.Invalid("List the invoices to apply the advance to.");
        try { subledger.clear(company, ids, "Customer advance " + d.number() + " applied", by.username()); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        long unapplied = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.id() == itemId).mapToLong(i -> -i.residualTxn()).sum();
        List<Object> apps = d.data().get("applications") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        apps.add(Data.mapOf("documents", chosen, "applied", -adv.residualTxn() - unapplied, "by", by.username()));
        return d.put("unapplied", unapplied).put("applications", apps);
    }

    private Doc adjustTax(Doc d, Map<String, Object> params, Principal by) {
        long amt = Data.lng(params, "taxAmount"), out = Data.lng(d.data(), "taxOutstanding");
        String invoice = Data.str(params, "invoice");
        if (amt <= 0 || amt > out) throw new PlatformException.Invalid("The tax to set off is more than zero and not more than the " + out + " still outstanding.");
        if (invoice == null || invoice.isBlank()) throw new PlatformException.Invalid("Name the invoice the tax is set off against.");
        List<Object> adj = d.data().get("taxAdjustments") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        PostingResult r = posting.post(new PostingRequest(FiW3Ar.EV_ADVANCE_TAX_ADJUST, d.companyCode(), LocalDate.parse(Data.str(params, "postingDate")), d.currency(), "fi", "FI_ADVANCE", d.number() + "/TAXADJ/" + (adj.size() + 1),
                Data.str(d.data(), "customer"), "Tax on advance " + d.number() + " set off against " + invoice, invoice, Map.of(), List.of(new PostingRequest.Item("TAX", amt)), List.of(), by.username()));
        adj.add(Data.mapOf("invoice", invoice, "tax", amt, "fiNumber", r.documentNumber()));
        return d.put("taxOutstanding", out - amt).put("taxAdjustments", adj);
    }

    private Doc refund(Doc d, Map<String, Object> params, Principal by) {
        String company = d.companyCode(), customer = Data.str(d.data(), "customer");
        long itemId = Data.lng(d.data(), "advanceItem");
        long unapplied = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.id() == itemId).mapToLong(i -> -i.residualTxn()).sum();
        if (unapplied <= 0) throw new PlatformException.Conflict("Nothing is left to refund.");
        long total = d.amount(), taxTotal = Data.lng(d.data(), "taxAmount"), out = Data.lng(d.data(), "taxOutstanding");
        long tax = Math.min(out, java.math.BigDecimal.valueOf(taxTotal).multiply(java.math.BigDecimal.valueOf(unapplied)).divide(java.math.BigDecimal.valueOf(total), 0, java.math.RoundingMode.HALF_UP).longValueExact());
        List<PostingRequest.Item> items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", unapplied)));
        if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
        PostingResult r = posting.post(new PostingRequest(FiW3Ar.EV_ADVANCE_REFUND, company, LocalDate.parse(Data.str(params, "postingDate")), d.currency(), "fi", "FI_ADVANCE", d.number() + "/REFUND", customer,
                "Refund of customer advance " + d.number(), Data.str(d.data(), "bankReference"), Map.of(), items, List.of(), by.username()));
        long refundItem = -1;
        for (OpenItem i : subledger.openItems(company, "AR", customer, true)) if (i.entryNumber().equals(r.documentNumber())) refundItem = i.id();
        if (refundItem < 0) throw new PlatformException.Conflict("The refund " + r.documentNumber() + " produced no open item to clear against the advance.");
        try { subledger.clear(company, List.of(itemId, refundItem), "Customer advance " + d.number() + " refunded", by.username()); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        return d.put("unapplied", 0L).put("refunded", unapplied).put("taxOutstanding", out - tax).put("refundNumber", r.documentNumber());
    }

    // ---- payroll journal --------------------------------------------------------------------------------------------------------

    Doc beforeSavePayroll(Doc d) {
        List<String> errors = new ArrayList<>();
        java.util.Map<String, Long> sums = new java.util.HashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String c = Data.str(l, "component");
            if (c == null || !FiW3Ar.PAYROLL_COMPONENTS.contains(c)) { errors.add("Component " + c + " is not one of " + FiW3Ar.PAYROLL_COMPONENTS + "."); continue; }
            if (Data.lng(l, "amount") <= 0) errors.add("Every amount must be more than zero.");
            sums.merge(c, Data.lng(l, "amount"), Long::sum);
        }
        if (Data.lines(d.data()).isEmpty()) errors.add("The journal has no lines.");
        long debit = sums.getOrDefault("EXPENSE", 0L) + sums.getOrDefault("EMPLOYER_COST", 0L);
        long credit = sums.getOrDefault("NET_PAY", 0L) + sums.getOrDefault("STATUTORY", 0L) + sums.getOrDefault("EMPLOYER_PAYABLE", 0L) + sums.getOrDefault("OTHER_DEDUCTIONS", 0L);
        if (errors.isEmpty() && debit != credit) errors.add("The journal does not balance: expense and employer cost " + debit + ", payables " + credit + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(debit);
    }

    Doc postPayroll(Doc d, Principal by) {
        on(FiW3Ar.CFG_PAYROLL, d.companyCode(), "Payroll posting");
        beforeSavePayroll(d);
        List<PostingRequest.Item> items = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String cc = Data.str(l, "costCentre");
            PostingRequest.Item it = new PostingRequest.Item(Data.str(l, "component"), Data.lng(l, "amount"), Map.of(), Data.str(l, "memo"));
            items.add(cc == null ? it : it.withLedger(LineDimensions.of(cc, null, null, null, null)));
        }
        PostingResult r = posting.post(new PostingRequest(FiW3Ar.EV_PAYROLL, d.companyCode(), d.docDate(), d.currency(), "fi", "FI_PAYROLL", d.number(), null,
                "Payroll " + Data.str(d.data(), "period") + " " + Data.str(d.data(), "payrollRun"), Data.str(d.data(), "payrollRun"), Map.of(), items, List.of(), by.username()));
        return d.put("fiNumber", r.documentNumber()).put("fiDocument", r.documentId());
    }

    // ---- partner netting (FI-102) -----------------------------------------------------------------------------------------------

    Doc postNetting(Doc d, Principal by) {
        String company = d.companyCode(), partner = Data.str(d.data(), "partner");
        on(FiW3Ar.CFG_NETTING, company, "Partner netting");
        List<OpenItem> ar = select(company, "AR", partner, Data.str(d.data(), "receivables"), d.currency(), true), ap = select(company, "AP", partner, Data.str(d.data(), "payables"), d.currency(), false);
        long receivable = ar.stream().mapToLong(OpenItem::residualTxn).sum(), payable = ap.stream().mapToLong(OpenItem::residualTxn).sum();
        long amount = Math.min(receivable, payable);
        if (amount <= 0) throw new PlatformException.Invalid("Nothing to net: open receivables " + receivable + ", open payables " + payable + ".");
        PostingResult r = posting.post(new PostingRequest(FiW3Ar.EV_NETTING, company, d.docDate(), d.currency(), "fi", "FI_NETTING", d.number(), partner, "Netting " + d.number(), Data.str(d.data(), "reference"), Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), by.username()));
        OpenItem arCredit = null, apDebit = null;
        for (OpenItem i : subledger.openItems(company, "AR", partner, true)) if (i.entryNumber().equals(r.documentNumber()) && i.residualTxn() < 0) arCredit = i;
        for (OpenItem i : subledger.openItems(company, "AP", partner, true)) if (i.entryNumber().equals(r.documentNumber()) && i.residualTxn() < 0) apDebit = i;
        if (arCredit == null || apDebit == null) throw new PlatformException.Conflict("The netting " + r.documentNumber() + " did not produce the two open items: the AP_RECON and AR_RECON keys of PARTNER_NETTING must resolve to the reconciliation accounts.");
        List<Long> arIds = new ArrayList<>(ar.stream().map(OpenItem::id).toList()), apIds = new ArrayList<>(ap.stream().map(OpenItem::id).toList());
        arIds.add(arCredit.id()); apIds.add(apDebit.id());
        try {
            subledger.clear(company, arIds, "Netting " + d.number(), by.username());
            subledger.clear(company, apIds, "Netting " + d.number(), by.username());
        } catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        return d.put("fiNumber", r.documentNumber()).put("netted", amount).put("receivableOpen", receivable - amount).put("payableOpen", payable - amount);
    }

    private List<OpenItem> select(String company, String type, String partner, String docs, String currency, boolean receivable) {
        List<OpenItem> open = subledger.openItems(company, type, partner, true), out = new ArrayList<>();
        if (docs == null || docs.isBlank()) throw new PlatformException.Invalid("List the " + (receivable ? "customer" : "vendor") + " invoices to net.");
        for (String no : docs.split(",")) {
            String n = no.trim();
            if (n.isEmpty()) continue;
            OpenItem it = open.stream().filter(i -> i.entryNumber().equals(n) && i.residualTxn() > 0).findFirst()
                    .orElseThrow(() -> new PlatformException.Invalid("Document " + n + " is not an open " + (receivable ? "customer invoice" : "vendor invoice") + " of partner " + partner + "."));
            if (!it.currency().equals(currency)) throw new PlatformException.Invalid("Document " + n + " is in " + it.currency() + ", the netting in " + currency + ".");
            out.add(it);
        }
        return out;
    }
}
