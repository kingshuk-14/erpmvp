package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Vendor invoice without purchase order (FB60) and vendor credit or debit memo (FB65), approval A-1302. The expense account of a line comes from account determination (key EXPENSE of the
 * event, material group = the line's category), never from the document; the cost object goes to the ledger dimensions (A-1300). Posting is the only thing that touches the ledger, through
 * PostingApi. Everything is refused while the feature switch is off. A credit memo that names the invoice it corrects is linked for TDS (TDSCREDITLINK) when TDS payable is on.
 */
@Component
public class ApInvoiceHook implements DocHook {
    private final PayablesControls controls;
    private final PostingApi posting;
    private final SubledgerService subledger;
    private final RecordStores stores;
    private final OrgDirectory org;
    private final ConfigApi config;
    private final TdsPayableService tds;
    private final NumberingApi numbering;
    private final Clock clock;

    public ApInvoiceHook(PayablesControls controls, PostingApi posting, SubledgerService subledger, RecordStores stores, OrgDirectory org, ConfigApi config, TdsPayableService tds, NumberingApi numbering, Clock clock) {
        this.controls = controls; this.posting = posting; this.subledger = subledger; this.stores = stores; this.org = org; this.config = config; this.tds = tds; this.numbering = numbering; this.clock = clock;
    }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return NONPO_INVOICE; }

    @Override public boolean handles(String k) { return NONPO_INVOICE.equals(k) || VENDOR_MEMO.equals(k); }

    private static boolean memo(Doc d) { return VENDOR_MEMO.equals(d.kind()); }

    private String flag(Doc d) { return memo(d) ? CFG_MEMO : CFG_NONPO; }

    private String label(Doc d) { return memo(d) ? "Vendor credit and debit memos" : "Vendor invoices without purchase order"; }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String company = d.companyCode();
        controls.require(flag(d), company, label(d));
        List<String> errors = new ArrayList<>();
        if (org.companyCurrency(company).isEmpty()) throw new PlatformException.Invalid("Company code " + company + " is not set up.");
        controls.checkCurrency(company, d.currency());
        BigDecimalCheck.rate(Data.str(d.data(), "exchangeRate"), controls.isForeign(company, d.currency()), errors);
        long gross = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("At least one line is required.");
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            long net = Data.lng(l, "net"), tax = Data.lng(l, "tax");
            if (net <= 0) errors.add("Line " + n + ": the net amount must be positive.");
            if (tax < 0) errors.add("Line " + n + ": the tax cannot be negative.");
            if (Data.str(l, "wbs") != null && Data.str(l, "project") == null) errors.add("Line " + n + ": a WBS element needs its project.");
            if (config.bool(CFG_NONPO_COST_OBJECT, company) && Data.str(l, "costCentre") == null && Data.str(l, "project") == null) errors.add("Line " + n + ": name a cost centre or a project (" + CFG_NONPO_COST_OBJECT + ").");
            gross += net + tax;
        }
        String vendor = Data.str(d.data(), "vendor");
        if (!memo(d)) {
            String no = Data.str(d.data(), "vendorInvoiceNo").trim();
            for (Doc o : stores.of("fi").list(RecordStore.Query.of(NONPO_INVOICE).partner(vendor).data("vendorInvoiceNo", no).limit(20)))
                if (!o.number().equals(d.number()) && ("DRAFT".equals(o.status()) || "POSTED".equals(o.status()))) errors.add("Vendor invoice number " + no + " of vendor " + vendor + " already exists as " + o.number() + " (duplicate invoice).");
        } else {
            String against = Data.str(d.data(), "againstInvoice");
            if (against != null) {
                OpenItem inv = subledger.openItems(company, "AP", vendor, false).stream().filter(i -> i.entryNumber().equals(against) && i.amountTxn() > 0).findFirst().orElse(null);
                if (inv == null) errors.add("Document " + against + " is not an invoice of vendor " + vendor + " in company code " + company + ".");
                else {
                    if (!inv.currency().equals(d.currency())) errors.add("The memo is in " + d.currency() + " and the invoice in " + inv.currency() + ".");
                    if ("CREDIT".equals(Data.str(d.data(), "memoType")) && gross > inv.amountTxn()) errors.add("The credit memo " + gross + " is more than the invoice " + inv.amountTxn() + " (minor units).");
                }
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(gross);
    }

    /** Rate text check kept apart so the rule reads in one place. */
    static final class BigDecimalCheck {
        static void rate(String text, boolean foreign, List<String> errors) {
            if (!foreign && text != null && !text.isBlank()) errors.add("An exchange rate is only for a foreign currency.");
            else try { PayablesControls.rate(text); } catch (PlatformException.Invalid e) { errors.add(e.getMessage()); }
        }
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, Data.str(params, "reason"), by);
            default -> d;
        };
    }

    private Doc post(Doc d, Principal by) {
        String company = d.companyCode();
        controls.require(flag(d), company, label(d));
        if (config.bool(CFG_NONPO_SEPARATE_POSTER, company) && by.username().equals(d.createdBy()))
            throw new PlatformException.Forbidden("The person who created this document cannot post it: a second person must (" + CFG_NONPO_SEPARATE_POSTER + ").");
        controls.checkCurrency(company, d.currency());
        List<PostingRequest.Item> items = new ArrayList<>();
        long net = 0, tax = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String project = Data.str(l, "project");
            LineDimensions dims = LineDimensions.of(Data.str(l, "costCentre"), null, null, project, LineDimensions.qualifiedWbs(project, Data.str(l, "wbs")));
            String memoText = Data.str(l, "description") == null ? Data.str(l, "category") : Data.str(l, "description");
            items.add(new PostingRequest.Item("NET", Data.lng(l, "net"), Map.of("materialGroup", Data.str(l, "category")), memoText, dims));
            net += Data.lng(l, "net"); tax += Data.lng(l, "tax");
        }
        if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
        items.add(new PostingRequest.Item("GROSS", net + tax));
        boolean credit = memo(d) && "CREDIT".equals(Data.str(d.data(), "memoType"));
        String event = credit ? EV_NONPO_CREDIT : EV_NONPO_INVOICE;
        String ref = memo(d) ? Data.str(d.data(), "vendorRef") : Data.str(d.data(), "vendorInvoiceNo");
        String text = (memo(d) ? (credit ? "Vendor credit memo " : "Vendor debit memo ") : "Vendor invoice ") + ref + " (" + d.number() + ")";
        PostingResult r = posting.post(new PostingRequest(event, company, d.docDate(), d.currency(), "fi", memo(d) ? SRC_MEMO : SRC_NONPO, d.number(), Data.str(d.data(), "vendor"), text, ref, Map.of(), items, List.of(), by.username(),
                PayablesControls.rate(Data.str(d.data(), "exchangeRate"))));
        if (credit && Data.str(d.data(), "againstInvoice") != null && tds != null && tds.enabled(company)) linkForTds(d, r.documentNumber(), by);
        return d.put("fiNumber", r.documentNumber());
    }

    private void linkForTds(Doc memo, String creditEntry, Principal by) {
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Map<String, Object> data = Data.mapOf("companyCode", memo.companyCode(), "party", Data.str(memo.data(), "vendor"), "creditEntry", creditEntry, "invoiceEntry", Data.str(memo.data(), "againstInvoice"), "note", "Vendor memo " + memo.number());
        Doc link = new Doc(0, FiTds.TDSCREDITLINK, numbering.next("FI_" + FiTds.TDSCREDITLINK, "*", 0), memo.companyCode(), FiTds.S_ACTIVE, Data.str(memo.data(), "vendor"), memo.docDate(), memo.currency(), 0, data, by.username(), at, by.username(), at, 0);
        tds.creditLinkBeforeSave(link, true);
        stores.of("fi").insert(link);
    }

    private Doc reverse(Doc d, String reason, Principal by) {
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("A reason is required.");
        posting.reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "fiNumber"), LocalDate.now(clock), reason.trim() + " (" + d.number() + ")", "fi", by.username()));
        return d.put("reversalReason", reason.trim());
    }
}
