package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.PeriodStatusQuery;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Answers {@link PeriodStatusQuery} from the fiscal periods of the ledger. */
@Component
public class PeriodStatusQueryImpl implements PeriodStatusQuery {
    private final LedgerStore store;

    public PeriodStatusQueryImpl(LedgerStore store) { this.store = store; }

    @Override
    public boolean isClosed(String companyCode, LocalDate date) {
        if (companyCode == null || date == null) return true;
        String id = FiscalCalendar.periodIdOf(date);
        return store.periods(companyCode).stream().filter(p -> p.id().equals(id)).findFirst().map(p -> p.status() == PeriodStatus.CLOSED).orElse(true);
    }
}
