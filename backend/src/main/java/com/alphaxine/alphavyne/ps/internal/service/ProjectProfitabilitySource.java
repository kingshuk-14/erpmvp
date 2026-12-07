package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Project costs for profitability analysis (CO-004): posted project cost bookings, carrying the project, the project's customer and the channel PROJECT. */
@Component
public class ProjectProfitabilitySource implements ProfitabilitySource {
    private final RecordStores stores;

    public ProjectProfitabilitySource(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Fact> facts(String company, LocalDate from, LocalDate to) {
        RecordStore s = stores.of("ps");
        Map<String, String> customers = new HashMap<>();
        for (Doc p : s.list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(50_000))) customers.put(p.number(), Data.str(p.data(), "customer"));
        List<Fact> out = new ArrayList<>();
        for (Doc c : s.list(RecordStore.Query.of(PsDocTypes.COST).company(company).status("POSTED").limit(200_000))) {
            LocalDate d = c.docDate();
            if (d == null || (from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
            String prj = Data.str(c.data(), "project");
            out.add(new Fact("PS", Kind.PROJECT_COST, c.number(), d, c.currency(), "(project work)", customers.get(prj), "PROJECT", prj, c.amount()));
        }
        return out;
    }
}
