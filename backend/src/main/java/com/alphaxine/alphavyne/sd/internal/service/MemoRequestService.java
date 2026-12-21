package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Credit and debit memo requests (A-1301, SD gap "credit memo request without return"): a request is written, submitted, approved by a different person, and released to billing by a
 * person who did not write it; only the release posts (SALES_CREDIT_MEMO or SALES_DEBIT_MEMO). A credit memo can never exceed what is left of the invoice it corrects. Behind
 * sd.memo_request.enabled (default off). Tax is entered, never calculated here.
 */
@Service
public class MemoRequestService {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;

    public MemoRequestService(RecordStores stores, PostingApi posting, ConfigApi config) { this.stores = stores; this.posting = posting; this.config = config; }

    private RecordStore store() { return stores.of("sd"); }

    private void requireOn(String company) {
        if (!config.bool(SdRevenue.CFG_MEMO_REQUEST, company)) throw new PlatformException.Conflict("Credit and debit memo requests are switched off (configuration " + SdRevenue.CFG_MEMO_REQUEST + ").");
    }

    /** Net and tax of the invoice a memo corrects, or null when it cannot be told (a delivery billing does not carry its net as a field). */
    private long[] invoiceAmounts(String type, String number) {
        String kind = switch (type) { case "SVCINV" -> SdRevenue.SVCINV; case "PROJBILL" -> SdDocTypes.PROJBILL; default -> SdDocTypes.BILLING; };
        Optional<Doc> inv = store().find(kind, number);
        if (inv.isEmpty()) return null;
        Doc i = inv.get();
        if (!"POSTED".equals(i.status())) return new long[] {-1, 0};
        if (i.data().get("net") != null) return new long[] {Data.lng(i.data(), "net"), i.data().get("tax") == null ? 0 : Data.lng(i.data(), "tax")};
        return null;
    }

    private long alreadyCredited(String type, String number, String except) {
        long sum = 0;
        for (Doc r : store().list(RecordStore.Query.of(SdRevenue.BILLREQ).data("refNumber", number).limit(100_000)))
            if (!r.number().equals(except) && type.equals(Data.str(r.data(), "refType")) && "CREDIT".equals(Data.str(r.data(), "requestType")) && List.of("SUBMITTED", "APPROVED", "RELEASED").contains(r.status())) sum += Data.lng(r.data(), "net");
        return sum;
    }

    Doc beforeSave(Doc d, Principal by, boolean creating) {
        requireOn(d.companyCode());
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        long net = 0, tax = 0;
        for (Map<String, Object> l : lines) { net += Data.lng(l, "amount"); tax += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount"); }
        if (net <= 0) errors.add("The memo must be for an amount greater than zero.");
        String type = Data.str(d.data(), "refType"), num = Data.str(d.data(), "refNumber"), rt = Data.str(d.data(), "requestType");
        if ("NONE".equals(type)) { if (num != null) errors.add("An invoice number is given but the invoice type is NONE."); }
        else if (num == null) errors.add("Give the number of the invoice the memo corrects, or choose NONE.");
        else {
            long[] amt = invoiceAmounts(type, num);
            if (amt == null && !"BILLING".equals(type)) errors.add("Invoice " + num + " does not exist.");
            else if (amt != null && amt[0] < 0) errors.add("Invoice " + num + " is not posted.");
            else if (amt != null && "CREDIT".equals(rt) && net + alreadyCredited(type, num, d.number()) > amt[0]) errors.add("The credit memos for invoice " + num + " would exceed its net amount " + amt[0] + ".");
        }
        String rc = Data.str(d.data(), "reasonCode");
        if (rc != null) {
            String applies = store().find("ref." + SdRevenue.MEMO_REASON, rc).map(x -> Data.str(x.data(), "appliesTo")).orElse("BOTH");
            if (!"BOTH".equals(applies) && !applies.equals(rt)) errors.add("Reason " + rc + " applies to " + applies + " memos only.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("net", net); m.put("tax", tax); m.put("lines", lines);
        return d.withData(m).withAmount(net + tax);
    }

    private void makerChecker(Doc d, String what, Principal by) {
        if (!config.bool(SdRevenue.CFG_SELF_APPROVAL, d.companyCode()) && by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("Maker-checker: the person who wrote the request cannot " + what + " it.");
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "submit" -> { requireOn(d.companyCode()); return d.put("submittedBy", by.username()); }
            case "approve" -> { makerChecker(d, "approve", by); return d.put("approvedBy", by.username()); }
            case "reject" -> { return d.put("rejectedBy", by.username()).put("rejectReason", Data.str(params, "reason")); }
            case "release" -> {
                requireOn(d.companyCode());
                makerChecker(d, "release", by);
                boolean credit = "CREDIT".equals(Data.str(d.data(), "requestType"));
                long net = Data.lng(d.data(), "net"), tax = Data.lng(d.data(), "tax");
                String type = Data.str(d.data(), "refType"), num = Data.str(d.data(), "refNumber");
                if (credit && !"NONE".equals(type)) {   // re-check at release: the invoice may have been credited meanwhile
                    long[] amt = invoiceAmounts(type, num);
                    if (amt != null && (amt[0] < 0 || net + alreadyCreditedReleased(type, num, d.number()) > amt[0])) throw new PlatformException.Invalid("The credit would exceed what is left of invoice " + num + ".");
                }
                List<PostingRequest.Item> items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", net + tax), new PostingRequest.Item("NET", net)));
                if (tax > 0) items.add(new PostingRequest.Item("TAX", tax));
                PostingResult r = posting.post(new PostingRequest(credit ? BusinessEvents.SALES_CREDIT_MEMO : FiRevenue.SALES_DEBIT_MEMO, d.companyCode(), d.docDate(), d.currency(), "sd", SdRevenue.SOURCE_MEMO, d.number(), d.partnerId(),
                        (credit ? "Credit memo " : "Debit memo ") + d.number() + " " + Data.str(d.data(), "reason"), d.number(), Map.of(), items, List.of(), by.username())
                        .withLedgerDimensions(LineDimensions.of(null, null, null, Data.str(d.data(), "project"), null)));
                return d.put("releasedBy", by.username()).put("fiDocument", r.documentId()).put("fiNumber", r.documentNumber());
            }
            default -> { return d; }
        }
    }

    private long alreadyCreditedReleased(String type, String number, String except) {
        long sum = 0;
        for (Doc r : store().list(RecordStore.Query.of(SdRevenue.BILLREQ).data("refNumber", number).status("RELEASED").limit(100_000)))
            if (!r.number().equals(except) && type.equals(Data.str(r.data(), "refType")) && "CREDIT".equals(Data.str(r.data(), "requestType"))) sum += Data.lng(r.data(), "net");
        return sum;
    }
}
