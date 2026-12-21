package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Manual vendor payment, payment on account and vendor advance (A-1302; F-53, F-58, F-47). PAYMENT settles the listed invoices and credit memos (a smaller amount leaves the rest of the largest
 * invoice open); ON_ACCOUNT and ADVANCE leave an open debit item that {@code apply} later clears against invoices. TDS on a payment of invoices reuses the payable engine (TdsPayableService) and
 * only in full settlement; there is no withholding on an advance (approval A-1355). A foreign-currency payment needs the FX gate and posts the realised difference through the clearing.
 * The vendor bank gate applies while fi.ap.vendorbank.enabled is on.
 */
@Component
public class VendorPaymentHook implements DocHook {
    private final PayablesControls controls;
    private final PostingApi posting;
    private final SubledgerService subledger;
    private final TdsPayableService tds;
    private final OrgDirectory org;
    private final Clock clock;

    public VendorPaymentHook(PayablesControls controls, PostingApi posting, SubledgerService subledger, TdsPayableService tds, OrgDirectory org, Clock clock) {
        this.controls = controls; this.posting = posting; this.subledger = subledger; this.tds = tds; this.org = org; this.clock = clock;
    }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return VENDOR_PAY; }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String company = d.companyCode();
        controls.require(CFG_PAY, company, "Manual vendor payments and advances");
        if (org.companyCurrency(company).isEmpty()) throw new PlatformException.Invalid("Company code " + company + " is not set up.");
        controls.checkCurrency(company, d.currency());
        List<String> errors = new ArrayList<>();
        try { PayablesControls.rate(Data.str(d.data(), "exchangeRate")); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); }
        if (!controls.isForeign(company, d.currency()) && Data.str(d.data(), "exchangeRate") != null) errors.add("An exchange rate is only for a foreign currency.");
        if (d.amount() <= 0) errors.add("The amount must be positive.");
        String payKind = Data.str(d.data(), "payKind");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if ("PAYMENT".equals(payKind) && lines.isEmpty()) errors.add("A payment lists the documents it settles; use ON_ACCOUNT or ADVANCE for a payment without documents.");
        if (!"PAYMENT".equals(payKind) && !lines.isEmpty()) errors.add("A payment on account or an advance lists no documents; apply it to invoices afterwards.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "apply" -> apply(d, Data.str(params, "documents"), by);
            case "reverse" -> reverse(d, Data.str(params, "reason"), by);
            default -> d;
        };
    }

    private List<OpenItem> select(String company, String vendor, List<String> docs, String currency) {
        List<OpenItem> all = subledger.openItems(company, "AP", vendor, true), out = new ArrayList<>();
        for (String n : docs) {
            OpenItem i = all.stream().filter(x -> x.entryNumber().equals(n)).findFirst().orElseThrow(() -> new PlatformException.Invalid("Document " + n + " is not an open item of vendor " + vendor + " in company code " + company + "."));
            if (!i.currency().equals(currency)) throw new PlatformException.Invalid("Document " + n + " is in " + i.currency() + ", the payment in " + currency + ".");
            out.add(i);
        }
        return out;
    }

    private Doc post(Doc d, Principal by) {
        String company = d.companyCode(), vendor = Data.str(d.data(), "vendor"), kind = Data.str(d.data(), "payKind");
        controls.require(CFG_PAY, company, "Manual vendor payments and advances");
        controls.checkCurrency(company, d.currency());
        String block = controls.bankBlock(company, vendor, d.docDate());
        if (block != null) throw new PlatformException.Conflict("Payment refused: " + block + ".");
        java.math.BigDecimal rate = PayablesControls.rate(Data.str(d.data(), "exchangeRate"));
        long amount = d.amount();
        Doc out = d;
        String bank = controls.paymentAccount(vendor).map(Doc::number).orElse(null);
        if (bank != null) out = out.put("bankCode", bank);
        if (!"PAYMENT".equals(kind)) {
            PostingResult r = posting.post(new PostingRequest("ADVANCE".equals(kind) ? EV_VENDOR_ADVANCE : BusinessEvents.VENDOR_PAYMENT, company, d.docDate(), d.currency(), "fi", SRC_PAY, d.number(), vendor,
                    ("ADVANCE".equals(kind) ? "Vendor advance " : "Payment on account ") + d.number(), Data.str(d.data(), "reference"), Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), by.username(), rate));
            return out.put("fiNumber", r.documentNumber());
        }
        List<String> docs = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) docs.add(Data.str(l, "document"));
        List<OpenItem> items = select(company, vendor, docs, d.currency());
        long net = items.stream().mapToLong(OpenItem::residualTxn).sum();
        if (amount > net) throw new PlatformException.Invalid("The payment " + amount + " is more than the open amount of the listed documents " + net + "; use ON_ACCOUNT or ADVANCE for the excess.");
        if (items.stream().noneMatch(i -> i.residualTxn() > 0)) throw new PlatformException.Invalid("List at least one invoice to settle.");
        boolean withTds = tds != null && tds.enabled(company);
        PostingResult r;
        long tdsMinor = 0;
        String tdsEntry = null;
        Map<String, Object> tdsPos = Map.of();
        if (withTds) {
            if (amount != net) throw new PlatformException.Conflict("TDS payable is on: pay the listed documents in full (" + net + "); a part payment with withholding is not supported.");
            if (controls.isForeign(company, d.currency())) throw new PlatformException.Conflict("TDS payable is on: a foreign-currency payment with withholding is not supported.");
            TdsPayableService.Preview pv = tds.preview(company, vendor, items, d.docDate());
            if (pv.refused()) {
                String exc = tds.raise(company, vendor, d.docDate(), d.currency(), d.number(), pv.reason(), by);
                throw new PlatformException.Conflict("TDS refused (exception " + exc + "): " + pv.reason());
            }
            TdsPayableService.Paid paid = tds.pay(d.number(), company, vendor, items, net, d.docDate(), d.currency(), pv.applicable() ? pv.tdsMinor() : 0, by);
            r = paid.result(); tdsMinor = paid.tdsMinor(); tdsEntry = paid.entry(); tdsPos = paid.position();
        } else {
            r = posting.post(new PostingRequest(BusinessEvents.VENDOR_PAYMENT, company, d.docDate(), d.currency(), "fi", SRC_PAY, d.number(), vendor, "Vendor payment " + d.number(), Data.str(d.data(), "reference"),
                    Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), by.username(), rate));
        }
        OpenItem pay = subledger.openItems(company, "AP", vendor, true).stream().filter(i -> i.entryNumber().equals(r.documentNumber())).findFirst()
                .orElseThrow(() -> new PlatformException.Conflict("The payment " + r.documentNumber() + " produced no open item; check that the VENDOR_PAYMENT payable account is the AP reconciliation account."));
        List<Long> ids = new ArrayList<>(items.stream().map(OpenItem::id).toList());
        ids.add(pay.id());
        List<Object> before = new ArrayList<>();
        for (OpenItem i : items) before.add(Data.mapOf("item", i.id(), "residualTxn", i.residualTxn(), "residualLocal", i.residualLocal()));
        before.add(Data.mapOf("item", pay.id(), "residualTxn", pay.residualTxn(), "residualLocal", pay.residualLocal()));
        Clearing c = subledger.clear(company, ids, "Vendor payment " + d.number(), by.username());
        return out.put("fiNumber", r.documentNumber()).put("clearingId", c.id()).put("before", before).put("tdsMinor", tdsMinor).put("tdsEntry", tdsEntry).put("tdsPosition", tdsPos);
    }

    private Doc apply(Doc d, String documents, Principal by) {
        String company = d.companyCode(), vendor = Data.str(d.data(), "vendor");
        if ("PAYMENT".equals(Data.str(d.data(), "payKind"))) throw new PlatformException.Invalid("A payment that listed its documents is already applied.");
        List<String> docs = new ArrayList<>();
        for (String s : documents.split(",")) if (!s.isBlank()) docs.add(s.trim());
        if (docs.isEmpty()) throw new PlatformException.Invalid("Name the invoices to apply it to.");
        String fi = Data.str(d.data(), "fiNumber");
        OpenItem pay = subledger.openItems(company, "AP", vendor, true).stream().filter(i -> i.entryNumber().equals(fi) && i.residualTxn() < 0).findFirst()
                .orElseThrow(() -> new PlatformException.Conflict("Nothing of " + d.number() + " is open any more: it is already applied."));
        List<OpenItem> inv = select(company, vendor, docs, d.currency());
        if (inv.stream().anyMatch(i -> i.residualTxn() <= 0)) throw new PlatformException.Invalid("Apply to invoices only (positive open items).");
        List<Long> ids = new ArrayList<>(inv.stream().map(OpenItem::id).toList());
        ids.add(pay.id());
        Clearing c = subledger.clear(company, ids, "Application of " + d.number(), by.username());
        List<Object> apps = new ArrayList<>();
        if (d.data().get("applications") instanceof List<?> l) apps.addAll(l);
        apps.add(Data.mapOf("clearingId", c.id(), "documents", docs, "by", by.username(), "date", LocalDate.now(clock).toString()));
        return d.put("applications", apps);
    }

    @SuppressWarnings("unchecked")
    private Doc reverse(Doc d, String reason, Principal by) {
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("A reason is required.");
        String company = d.companyCode(), vendor = Data.str(d.data(), "vendor");
        if (d.data().get("clearingId") != null) {
            Map<String, Object> pay = new LinkedHashMap<>();
            pay.put("vendor", vendor); pay.put("before", d.data().get("before")); pay.put("clearingId", d.data().get("clearingId")); pay.put("fiNumber", Data.str(d.data(), "fiNumber"));
            pay.put("tdsEntry", Data.str(d.data(), "tdsEntry")); pay.put("tdsPosition", d.data().get("tdsPosition"));
            if (tds != null) tds.reversePayment(d.number(), company, pay, reason, by);
            else {
                List<SubledgerService.Restore> before = new ArrayList<>();
                for (Object o : (List<Object>) d.data().get("before")) { Map<String, Object> m = (Map<String, Object>) o; before.add(new SubledgerService.Restore(Data.lng(m, "item"), Data.lng(m, "residualTxn"), Data.lng(m, "residualLocal"))); }
                subledger.restoreClearing(company, Data.lng(d.data(), "clearingId"), before, reason, by.username());
                posting.reverse(new ReversalRequest(company, Data.str(d.data(), "fiNumber"), LocalDate.now(clock), reason.trim(), "fi", by.username()));
            }
        } else {
            posting.reverse(new ReversalRequest(company, Data.str(d.data(), "fiNumber"), LocalDate.now(clock), reason.trim() + " (" + d.number() + ")", "fi", by.username()));
        }
        return d.put("reversalReason", reason.trim());
    }
}
