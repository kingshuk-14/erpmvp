package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Customer invoice without a sales order (FI-076). The income account of a line comes from account determination (event SALES_BILLING, key REVENUE, material group = the category), never from the
 * document. No tax is computed or typed: the invoice is exempt, out of scope or nil rated, and a taxable supply is invoiced from Sales. Refused while fi.ar.manual_invoice_enabled is off.
 */
@Component
public class FiCustInvoiceHook implements DocHook {
    private final PostingApi posting;
    private final OrgDirectory org;
    private final ConfigApi config;
    private final Clock clock;

    public FiCustInvoiceHook(PostingApi posting, OrgDirectory org, ConfigApi config, Clock clock) { this.posting = posting; this.org = org; this.config = config; this.clock = clock; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiW2.CUSTINVOICE; }

    private void require(String company) {
        if (!config.bool(FiW2.CFG_MANUAL_INVOICE, company)) throw new PlatformException.Conflict("Customer invoices without a sales order are switched off (fi.ar.manual_invoice_enabled).");
    }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        require(d.companyCode());
        List<String> errors = new ArrayList<>();
        String local = org.companyCurrency(d.companyCode()).orElseThrow(() -> new PlatformException.Invalid("Company code " + d.companyCode() + " is not set up in Finance."));
        if (!local.equals(d.currency())) errors.add("The invoice is in the company currency " + local + " (a foreign-currency invoice is issued from Sales).");
        long gross = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("At least one line is required.");
        int n = 0;
        for (Map<String, Object> l : lines) { n++; if (Data.lng(l, "net") <= 0) errors.add("Line " + n + ": the amount must be positive."); gross += Data.lng(l, "net"); }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(gross);
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> {
                String reason = Data.str(params, "reason");
                if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("A reason is required.");
                posting.reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "fiNumber"), LocalDate.now(clock), reason.trim() + " (" + d.number() + ")", "fi", by.username()));
                yield d.put("reversalReason", reason.trim());
            }
            default -> d;
        };
    }

    private Doc post(Doc d, Principal by) {
        require(d.companyCode());
        List<PostingRequest.Item> items = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String text = Data.str(l, "description") == null ? Data.str(l, "category") : Data.str(l, "description");
            items.add(new PostingRequest.Item("NET", Data.lng(l, "net"), Map.of("materialGroup", Data.str(l, "category")), text));
            total += Data.lng(l, "net");
        }
        items.add(new PostingRequest.Item("GROSS", total));
        String ref = Data.str(d.data(), "reference");
        PostingResult r = posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, d.companyCode(), d.docDate(), d.currency(), "fi", FiW2.SRC_CUSTINVOICE, d.number(), Data.str(d.data(), "customer"),
                "Customer invoice " + d.number() + (ref == null ? "" : " " + ref), ref, Map.of(), items, List.of(), by.username()));
        return d.put("fiNumber", r.documentNumber());
    }
}
