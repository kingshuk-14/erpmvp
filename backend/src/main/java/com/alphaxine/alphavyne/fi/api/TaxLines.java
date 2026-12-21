package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.common.records.Data;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Turns the calculated tax components stored on document lines into posting items (one TAX item per determination key), so Finance resolves each tax account from the rules. */
public final class TaxLines {
    private TaxLines() {}

    /** The line field that {@link TaxApi#applyToLines} fills. */
    public static final String COMPONENTS = "taxComponents";

    /** @return TAX items grouped by determination key, or an empty list if no line carries calculated components (the caller then posts its single typed TAX item as before) */
    @SuppressWarnings("unchecked")
    public static List<PostingRequest.Item> items(List<Map<String, Object>> lines, String memo) {
        Map<String, Long> byKey = new LinkedHashMap<>(), rcm = new LinkedHashMap<>();
        long typed = 0;
        boolean any = false;
        for (Map<String, Object> l : lines) {
            Object c = l.get(COMPONENTS);
            if (!(c instanceof List<?> list)) { typed += l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount"); continue; }
            any = true;
            for (Object o : list) {
                Map<String, Object> m = (Map<String, Object>) o;
                byKey.merge(Data.str(m, "determinationKey"), Data.lng(m, "taxMinor"), Long::sum);
                if (Data.str(m, "rcmKey") != null) rcm.merge(Data.str(m, "rcmKey"), Data.lng(m, "taxMinor"), Long::sum);   // GST determination (A-1303): tax the buyer owes on reverse charge
            }
        }
        List<PostingRequest.Item> out = new ArrayList<>();
        if (!any) return out;
        byKey.forEach((key, amount) -> { if (amount > 0) out.add(new PostingRequest.Item("TAX", amount, Map.of("taxCode", key), memo + " (" + key + ")")); });
        rcm.forEach((key, amount) -> { if (amount > 0) out.add(new PostingRequest.Item("RCM_TAX", amount, Map.of("taxCode", key), memo + " reverse-charge liability (" + key + ")")); });
        if (typed > 0) out.add(new PostingRequest.Item("TAX", typed, Map.of(), memo + " (entered)"));
        return out;
    }
}
