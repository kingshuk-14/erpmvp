package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.notify.api.NotifyTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Output determination (PLATFORM-055): for a document type, company and partner country, the output rules that apply, one per channel. A rule that names the company and country
 * beats one that names only the company, which beats one that names only the country, which beats a general rule; ties go to the higher priority, then the lower code.
 * Nothing ships and no module calls it yet: documents keep their present outputs until a module asks (and the customer has configured rules).
 */
@Service
public class OutputDetermination {
    private final RecordStores stores;

    public OutputDetermination(RecordStores stores) { this.stores = stores; }

    private static boolean blank(String s) { return s == null || s.isBlank() || s.equals("*"); }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> resolve(String docType, String company, String country) {
        Map<String, Doc> best = new LinkedHashMap<>();
        Map<String, int[]> bestKey = new LinkedHashMap<>();
        String cc = country == null ? null : country.trim().toUpperCase(Locale.ROOT);
        for (Doc r : stores.of(NotifyTypes.MODULE).list(RecordStore.Query.of("ref." + NotifyTypes.OUTPUT_RULE).status("ACTIVE").limit(5000))) {
            if (!docType.equals(Data.str(r.data(), "docType"))) continue;
            String rc = Data.str(r.data(), "company"), ry = Data.str(r.data(), "country");
            if (!blank(rc) && !rc.equals(company)) continue;
            if (!blank(ry) && !ry.trim().equalsIgnoreCase(cc)) continue;
            int[] key = {(blank(rc) ? 0 : 2) + (blank(ry) ? 0 : 1), r.data().get("priority") == null ? 0 : (int) Data.lng(r.data(), "priority")};
            String ch = Data.str(r.data(), "channel");
            int[] cur = bestKey.get(ch);
            boolean better = cur == null || key[0] > cur[0] || (key[0] == cur[0] && key[1] > cur[1]) || (key[0] == cur[0] && key[1] == cur[1] && r.number().compareTo(best.get(ch).number()) < 0);
            if (better) { best.put(ch, r); bestKey.put(ch, key); }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (String ch : NotifyTypes.OUTPUT_CHANNELS) {
            Doc r = best.get(ch);
            if (r == null) continue;
            out.add(Data.mapOf("channel", ch, "rule", r.number(), "family", Data.str(r.data(), "family"), "language", Data.str(r.data(), "language"),
                    "copies", ch.equals("PRINT") ? (r.data().get("copies") == null ? 1L : Data.lng(r.data(), "copies")) : null));
        }
        return out;
    }
}
