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
 */
public record PostingRequest(String businessEvent, String companyCode, LocalDate postingDate, String currency, String sourceModule,
                             String sourceType, String sourceId, String partnerId, String narration, String reference,
                             Map<String, String> dimensions, List<Item> items, List<DocumentRef> follows, String postedBy) {

    public record Item(String component, long amount, Map<String, String> dimensions, String memo) {
        public Item(String component, long amount) { this(component, amount, Map.of(), null); }
    }
}
