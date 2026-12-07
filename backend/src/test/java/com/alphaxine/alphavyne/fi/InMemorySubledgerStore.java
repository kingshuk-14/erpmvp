package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.SubledgerStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InMemorySubledgerStore implements SubledgerStore {
    private final Map<Long, OpenItem> items = new LinkedHashMap<>();
    private final List<Clearing> clearings = new ArrayList<>();
    private long seq = 0;

    @Override public long insertOpenItem(OpenItem i) {
        long id = ++seq;
        items.put(id, new OpenItem(id, i.companyCode(), i.subledger(), i.partnerId(), i.entryNumber(), i.lineNo(), i.accountCode(), i.itemDate(),
                i.currency(), i.amountTxn(), i.amountLocal(), i.residualTxn(), i.residualLocal(), i.status(), i.clearingId()));
        return id;
    }

    @Override public List<OpenItem> items(String company, String subledger, String partner, boolean onlyOpen) {
        return items.values().stream().filter(i -> i.companyCode().equals(company) && i.subledger().equals(subledger)
                && (partner == null || i.partnerId().equals(partner)) && (!onlyOpen || i.open()))
                .sorted(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).toList();
    }

    @Override public List<OpenItem> itemsOfEntry(String company, String entryNumber) {
        return items.values().stream().filter(i -> i.companyCode().equals(company) && i.entryNumber().equals(entryNumber)).toList();
    }

    @Override public List<OpenItem> lockItems(String company, List<Long> ids) {
        List<OpenItem> out = new ArrayList<>();
        for (Long id : ids) { OpenItem i = items.get(id); if (i != null && i.companyCode().equals(company)) out.add(i); }
        return out;
    }

    @Override public long insertClearing(Clearing c) {
        long id = clearings.size() + 1L;
        clearings.add(new Clearing(id, c.companyCode(), c.subledger(), c.partnerId(), c.kind(), c.note(), c.at(), c.by()));
        return id;
    }

    @Override public void updateItem(long id, long residualTxn, long residualLocal, String status, Long clearingId) {
        OpenItem i = items.get(id);
        items.put(id, new OpenItem(i.id(), i.companyCode(), i.subledger(), i.partnerId(), i.entryNumber(), i.lineNo(), i.accountCode(), i.itemDate(),
                i.currency(), i.amountTxn(), i.amountLocal(), residualTxn, residualLocal, status, clearingId));
    }

    public List<Clearing> clearings() { return clearings; }
}
