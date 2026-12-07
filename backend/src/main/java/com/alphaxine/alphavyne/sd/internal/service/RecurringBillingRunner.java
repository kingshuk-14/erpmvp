package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Bills every active plan that has periods due (SD-004): one transition per plan, so each plan commits or fails on its own and a failure never stops the others. */
@Service
public class RecurringBillingRunner {
    public record Result(String plan, int invoices, String error) {}

    private final RecordStores stores;
    private final DocEngine engine;
    private final RecurringBillingService service;

    public RecurringBillingRunner(RecordStores stores, DocEngine engine, RecurringBillingService service) { this.stores = stores; this.engine = engine; this.service = service; }

    public List<Result> run(LocalDate asOf, Principal by) {
        List<Result> out = new ArrayList<>();
        for (String status : new String[] {"ACTIVE", "ENDED"}) {
            for (Doc s : stores.of("sd").list(RecordStore.Query.of(SdExt.SUBSCRIPTION).status(status).limit(100_000))) {
                int n = service.due(s, asOf).size();
                if (n == 0) continue;
                try {
                    engine.transition("sd", SdExt.SUBSCRIPTION, s.number(), "ACTIVE".equals(status) ? "bill_due" : "bill_final", Map.of("asOf", asOf.toString()), by);
                    out.add(new Result(s.number(), n, null));
                } catch (PlatformException e) { out.add(new Result(s.number(), 0, e.getMessage())); }
            }
        }
        return out;
    }
}
