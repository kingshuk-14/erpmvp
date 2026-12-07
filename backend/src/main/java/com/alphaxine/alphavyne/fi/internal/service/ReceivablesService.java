package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ReceivablesService implements ReceivablesApi {
    private final SubledgerService subledger;

    public ReceivablesService(SubledgerService subledger) { this.subledger = subledger; }

    @Override
    public List<Receivable> open(String company, String customer) {
        return subledger.openItems(company, "AR", customer, true).stream().map(i -> new Receivable(i.id(), i.entryNumber(), i.itemDate(), i.currency(), i.amountTxn(), i.residualTxn())).toList();
    }

    @Override
    public long openBalanceLocal(String company, String customer) {
        return subledger.openItems(company, "AR", customer, true).stream().mapToLong(OpenItem::residualLocal).sum();
    }

    @Override
    public long residualOf(String company, String entryNumber) {
        return subledger.openItems(company, "AR", null, true).stream().filter(i -> i.entryNumber().equals(entryNumber)).mapToLong(OpenItem::residualTxn).sum();
    }
}
