package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Rules of the ledger dimension control record (A-1300): the code is an existing postable account and a default is not given for a dimension the same record forbids. */
@Component
public class LedgerDimRuleValidator implements RefValidator {
    private final LedgerStore ledger;

    public LedgerDimRuleValidator(LedgerStore ledger) { this.ledger = ledger; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiLedgerDims.LEDGER_DIM_RULE; }

    @Override
    public List<String> validate(Ctx cx) {
        List<String> e = new ArrayList<>();
        Account a = ledger.accounts().stream().filter(x -> x.code().equals(cx.code())).findFirst().orElse(null);
        if (a == null) e.add("The code must be an existing account of the chart; " + cx.code() + " does not exist.");
        else if (a.group()) e.add("Account " + cx.code() + " is a group account; a dimension rule applies to a postable account.");
        for (Kind k : new Kind[] {Kind.COST_CENTRE, Kind.PROFIT_CENTRE, Kind.SEGMENT}) {
            String def = Data.str(cx.data(), "default" + Character.toUpperCase(k.field().charAt(0)) + k.field().substring(1));
            if (def != null && FiLedgerDims.FORBIDDEN.equals(Data.str(cx.data(), k.field()))) e.add("A default " + k.label().toLowerCase() + " cannot be given for an account that forbids it.");
        }
        return e;
    }
}
