package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.GrIrBalanceProvider;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Gives Finance the GR/IR balance lines of the existing report (FI-045). Read only; the report decides what counts. */
@Component
public class GrIrBalanceAdapter implements GrIrBalanceProvider {
    private final GrIrReport report;

    public GrIrBalanceAdapter(GrIrReport report) { this.report = report; }

    @Override
    @SuppressWarnings("unchecked")
    public List<Item> balances(String companyCode, LocalDate asOf) {
        Principal system = new Principal("system", "system", "GR/IR balances for Finance", Set.of("*"), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of("*")));
        List<Item> out = new ArrayList<>();
        for (Object o : (List<Object>) report.report(companyCode, asOf, null, null, system).get("rows")) {
            Map<String, Object> r = (Map<String, Object>) o;
            out.add(new Item(Data.str(r, "po"), Data.lng(r, "poLine"), Data.str(r, "vendor"), Data.str(r, "currency"), Data.lng(r, "balance"), LocalDate.parse(Data.str(r, "oldestReceipt")), Data.lng(r, "ageDays")));
        }
        return out;
    }
}
