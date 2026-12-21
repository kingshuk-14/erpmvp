package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * A request to post a business event. The caller never names GL accounts: Finance resolves them from the determination rules
 * using the event, the company code and the dimensions (materialGroup, plant, partnerGroup, taxCode).
 *
 * @param businessEvent  e.g. {@link BusinessEvents#GR_FOR_PO}
 * @param currency       transaction currency (ISO) of every item; converted to the company's local and group currency
 * @param sourceModule   module issuing the business document (lower case, e.g. "mm")
 * @param sourceType     type of the business document (e.g. "MM_GR"); {@code sourceType:sourceId} is posted at most once per event
 * @param partnerId      business partner (masterdata number) for events with a sub-ledger line (AP / AR)
 * @param dimensions     defaults for every item; an item's own dimensions override them
 * @param items          amounts by component (e.g. NET, TAX, GROSS); positive, in minor units of {@code currency}
 * @param follows        earlier documents this one follows (e.g. the PO number), recorded in the document flow
 * @param postedBy       user name; defaults to the current user, else "system"
 * @param exchangeRate   optional document rate (company-currency units per 1 unit of {@code currency}, rate type M keyed by the user, WP-06); null = the master-data rate of the posting date
 * @param ledgerDimensions optional ledger dimensions (A-1300: cost centre, profit centre, segment, project, WBS) inherited by every line whose account does not forbid them; an item's own dimensions override them.
 *                         Ignored while fi.ledger.dimensions.enabled is off. Not to be confused with {@code dimensions}, which only steer account determination.
 */
public record PostingRequest(String businessEvent, String companyCode, LocalDate postingDate, String currency, String sourceModule,
                             String sourceType, String sourceId, String partnerId, String narration, String reference,
                             Map<String, String> dimensions, List<Item> items, List<DocumentRef> follows, String postedBy, java.math.BigDecimal exchangeRate,
                             LineDimensions ledgerDimensions) {

    /** The request without ledger dimensions (every caller before wave A2). */
    public PostingRequest(String businessEvent, String companyCode, LocalDate postingDate, String currency, String sourceModule,
                          String sourceType, String sourceId, String partnerId, String narration, String reference,
                          Map<String, String> dimensions, List<Item> items, List<DocumentRef> follows, String postedBy, java.math.BigDecimal exchangeRate) {
        this(businessEvent, companyCode, postingDate, currency, sourceModule, sourceType, sourceId, partnerId, narration, reference, dimensions, items, follows, postedBy, exchangeRate, null);
    }

    /** The same request with ledger dimensions for every line (the caller's cost object: cost centre, project, WBS...). */
    public PostingRequest withLedgerDimensions(LineDimensions d) {
        return new PostingRequest(businessEvent, companyCode, postingDate, currency, sourceModule, sourceType, sourceId, partnerId, narration, reference, dimensions, items, follows, postedBy, exchangeRate, d);
    }

    /** The request without a document rate: the rate of the posting date from master data applies to a foreign currency. */
    public PostingRequest(String businessEvent, String companyCode, LocalDate postingDate, String currency, String sourceModule,
                          String sourceType, String sourceId, String partnerId, String narration, String reference,
                          Map<String, String> dimensions, List<Item> items, List<DocumentRef> follows, String postedBy) {
        this(businessEvent, companyCode, postingDate, currency, sourceModule, sourceType, sourceId, partnerId, narration, reference, dimensions, items, follows, postedBy, null, null);
    }

    /** @param ledger ledger dimensions of the lines this item creates (A-1300); null = those of the request. */
    public record Item(String component, long amount, Map<String, String> dimensions, String memo, LineDimensions ledger) {
        public Item(String component, long amount) { this(component, amount, Map.of(), null, null); }

        public Item(String component, long amount, Map<String, String> dimensions, String memo) { this(component, amount, dimensions, memo, null); }

        public Item withLedger(LineDimensions d) { return new Item(component, amount, dimensions, memo, d); }
    }
}
