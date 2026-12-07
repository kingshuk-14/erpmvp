package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import java.util.List;

/** Persistence port for the AP / AR sub-ledger. */
public interface SubledgerStore {
    long insertOpenItem(OpenItem item);

    /** @param partner null = all partners; @param onlyOpen false = also cleared items. Ordered by date, id. */
    List<OpenItem> items(String company, String subledger, String partner, boolean onlyOpen);

    /** Items of one FI document (all statuses). */
    List<OpenItem> itemsOfEntry(String company, String entryNumber);

    /** The given items, locked for update for the rest of the transaction. Missing ids are simply absent. */
    List<OpenItem> lockItems(String company, List<Long> ids);

    long insertClearing(Clearing c);

    void updateItem(long id, long residualTxn, long residualLocal, String status, Long clearingId);
}
