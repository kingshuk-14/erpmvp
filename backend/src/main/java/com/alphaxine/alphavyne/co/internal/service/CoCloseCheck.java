package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.fi.api.CloseCheckProvider;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The Controlling item of the Finance close checklist (CO-022): every active allocation sequence has run completely and in order for the period. The check is DONE only when at least one active
 * sequence is configured and every one of them is complete; no sequence means the check cannot decide and FAILS (fail closed), so a company that does not use sequences leaves the task off its checklist.
 */
@Component
public class CoCloseCheck implements CloseCheckProvider {
    private final RecordStores stores;
    private final AllocationExtService allocations;

    public CoCloseCheck(RecordStores stores, AllocationExtService allocations) { this.stores = stores; this.allocations = allocations; }

    @Override public String check() { return CoW1.CLOSE_CHECK; }

    @Override
    @SuppressWarnings("unchecked")
    public Result evaluate(String companyCode, YearMonth period) {
        List<String> open = new ArrayList<>();
        int n = 0;
        for (Doc seq : stores.of("co").list(RecordStore.Query.of("ref." + CoA1.ALLOC_SEQUENCE).status("ACTIVE").limit(500))) {
            n++;
            Map<String, Object> r = allocations.checkSequence(seq.number(), companyCode, period.toString());
            if (!Boolean.TRUE.equals(r.get("complete"))) {
                for (Map<String, Object> s : (List<Map<String, Object>>) r.get("steps")) if (!"DONE".equals(s.get("status"))) open.add(seq.number() + " step " + s.get("step") + " " + s.get("cycle") + " " + s.get("status"));
            }
        }
        if (n == 0) return new Result(false, "No active allocation sequence is configured, so Controlling completeness cannot be judged. Define a sequence or leave this task off the checklist.");
        return open.isEmpty() ? new Result(true, n + " allocation sequence(s) ran completely and in order for " + period + ".") : new Result(false, "Controlling runs are not complete for " + period + ": " + String.join("; ", open) + ".");
    }
}
