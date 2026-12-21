package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Project invoices (advance, stage payment, retention release) as Sales billing documents posted to the customer receivable (PS-003). No delivery is involved; tax is entered, not calculated. */
@Service
public class ProjectBillingService implements ProjectBillingApi {
    public static final String SOURCE = "SD_PROJBILL";
    private static final String PROJECT_RETENTION_RELEASE_EVENT = BusinessEvents.PROJECT_RETENTION_RELEASE;
    private final RecordStores stores;
    private final PostingApi posting;
    private final NumberingApi numbering;
    private final Clock clock;

    public ProjectBillingService(RecordStores stores, PostingApi posting, NumberingApi numbering, Clock clock) { this.stores = stores; this.posting = posting; this.numbering = numbering; this.clock = clock; }

    private RecordStore store() { return stores.of("sd"); }

    @Override
    public Issued issue(Invoice i, Principal by) {
        List<String> errors = new ArrayList<>();
        if (i.net() <= 0) errors.add("The invoice amount must be greater than zero.");
        if (i.tax() < 0) errors.add("The tax amount cannot be negative.");
        if (i.customer() == null || i.customer().isBlank()) errors.add("The project has no customer to invoice; set the customer on the project.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (i.retention() < 0) throw new PlatformException.Invalid("The retention cannot be negative.");
        String number = numbering.next("SD_" + SdDocTypes.PROJBILL, "*", 0);
        List<PostingRequest.Item> items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", i.net() + i.tax()), new PostingRequest.Item("NET", i.net())));
        String event = BusinessEvents.SALES_BILLING;
        long booked = 0;
        if (i.retentionReceivable() && "RETENTION".equals(i.kind())) event = BusinessEvents.PROJECT_RETENTION_RELEASE;   // released from the retention receivable
        else if (i.retentionReceivable() && i.retention() > 0) {
            event = BusinessEvents.PROJECT_STAGE_BILLING; booked = i.retention();
            items = new ArrayList<>(List.of(new PostingRequest.Item("GROSS", i.net() + i.tax()), new PostingRequest.Item("RETENTION", booked), new PostingRequest.Item("WORK", i.net() + booked)));
        }
        if (i.tax() > 0) items.add(new PostingRequest.Item("TAX", i.tax()));
        PostingResult r = posting.post(new PostingRequest(event, i.companyCode(), i.date(), i.currency(), "sd", SOURCE, number, i.customer(), i.text(), number, Map.of(), items, List.of(), by.username())
                .withLedgerDimensions(com.alphaxine.alphavyne.fi.api.LineDimensions.of(null, null, null, i.project(), null)));   // A-1300: the project of the invoice (ignored while fi.ledger.dimensions.enabled is off)
        Map<String, Object> data = new LinkedHashMap<>(Data.mapOf("customer", i.customer(), "project", i.project(), "plan", i.plan(), "kind", i.kind(), "reference", i.reference(), "net", i.net(), "tax", i.tax(), "docDate", i.date().toString(), "fiNumber", r.documentNumber(), "fiDocument", r.documentId()));
        if (booked > 0) data.put("retentionBooked", booked);
        data.put("revenueBooked", PROJECT_RETENTION_RELEASE_EVENT.equals(event) ? 0L : booked > 0 ? i.net() + booked : i.net());   // A-1301: what this invoice credited to revenue
        if (i.advanceReference() != null && !i.advanceReference().isBlank()) data.put("advanceReference", i.advanceReference());
        Instant at = Instant.now(clock);
        store().insert(new Doc(0, SdDocTypes.PROJBILL, number, i.companyCode(), "POSTED", i.customer(), i.date(), i.currency(), i.net() + i.tax(), data, by.username(), at, by.username(), at, 0));
        return new Issued(number, r.documentNumber());
    }

    @Override
    public List<Posted> posted(String project) {
        List<Posted> out = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.PROJBILL).data("project", project).status("POSTED").limit(100_000)))
            out.add(new Posted(b.number(), b.docDate(), Data.str(b.data(), "kind"), Data.lng(b.data(), "net"), b.data().get("tax") == null ? 0L : Data.lng(b.data(), "tax"), Data.str(b.data(), "plan"), b.currency(), b.data().get("retentionBooked") == null ? 0L : Data.lng(b.data(), "retentionBooked")));
        out.sort(java.util.Comparator.comparing(Posted::date).thenComparing(Posted::number));
        return out;
    }

    @Override
    public void cancel(String number, String reason, Principal by) {
        Doc b = store().findForUpdate(SdDocTypes.PROJBILL, number).orElseThrow(() -> new PlatformException.Invalid("Project invoice " + number + " does not exist."));
        if (!"POSTED".equals(b.status())) throw new PlatformException.Invalid("Project invoice " + number + " is " + b.status() + ".");
        try { posting.reverse(new ReversalRequest(b.companyCode(), Data.str(b.data(), "fiNumber"), b.docDate(), reason, "sd", by.username())); }
        catch (PlatformException.Invalid | PlatformException.Conflict e) { throw new PlatformException.Invalid("The invoice cannot be cancelled: " + e.getMessage()); }
        Map<String, Object> m = new LinkedHashMap<>(b.data()); m.put("cancelReason", reason); m.put("cancelledBy", by.username());
        store().update(b.withStatus("CANCELLED").withData(m));
    }
}
