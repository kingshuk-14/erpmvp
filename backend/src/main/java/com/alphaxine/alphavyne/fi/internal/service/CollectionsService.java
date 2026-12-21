package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The collector worklist (FI-087): the customers with overdue receivables, what part of it is in dispute, the open promise to pay and the last and next collection activity. Read only; it
 * changes no open item and no dunning (a dispute does not block dunning by itself: that stays the customer's dunning block). Empty while {@code fi.collections.enabled} is off.
 */
@Service
public class CollectionsService {
    private final AgingService aging;
    private final RecordStores stores;
    private final ConfigApi config;

    public CollectionsService(AgingService aging, RecordStores stores, ConfigApi config) { this.aging = aging; this.stores = stores; this.config = config; }

    private List<Doc> docs(String kind, String company, String status) {
        List<Doc> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(kind).limit(10000);
        for (Doc d : stores.of("fi").list(status == null ? q : q.status(status))) if (company.equals(d.companyCode())) out.add(d);
        return out;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> worklist(String company, LocalDate asOf, String owner) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("asOf", asOf.toString());
        boolean on = config.bool(FiB1.CFG_COLLECTIONS, company);
        out.put("enabled", on);
        if (!on) { out.put("rows", List.of()); return out; }
        Map<String, long[]> overdue = new LinkedHashMap<>();   // overdue, total
        for (Map<String, Object> r : (List<Map<String, Object>>) aging.aging(company, "AR", asOf, null).get("rows")) {
            List<Long> b = (List<Long>) r.get("buckets");
            long od = 0;
            for (int i = 1; i < b.size(); i++) od += b.get(i);
            overdue.put((String) r.get("partner"), new long[] {od, (Long) r.get("total")});
        }
        Map<String, Long> disputed = new LinkedHashMap<>();
        Map<String, Integer> disputeCount = new LinkedHashMap<>();
        Set<String> ownerOf = new LinkedHashSet<>();
        for (Doc d : docs(FiB1.DISPUTE, company, "OPEN")) {
            String c = Data.str(d.data(), "customer");
            if (owner != null && !owner.isBlank() && !owner.equals(Data.str(d.data(), "owner"))) continue;
            disputed.merge(c, d.amount() != 0 ? d.amount() : Data.lng(d.data(), "amount"), Long::sum);
            disputeCount.merge(c, 1, Integer::sum);
            ownerOf.add(c);
        }
        Map<String, Doc> promise = new LinkedHashMap<>();
        for (Doc d : docs(FiB1.PROMISE, company, "OPEN")) promise.merge(Data.str(d.data(), "customer"), d, (a, b) -> Data.str(a.data(), "promisedOn").compareTo(Data.str(b.data(), "promisedOn")) <= 0 ? a : b);
        Map<String, String> last = new LinkedHashMap<>(), next = new LinkedHashMap<>();
        for (Doc d : docs(FiB1.COLLACT, company, null)) {
            String c = Data.str(d.data(), "customer"), on1 = Data.str(d.data(), "doneOn"), nx = Data.str(d.data(), "nextActionOn");
            last.merge(c, on1, (a, b) -> a.compareTo(b) >= 0 ? a : b);
            if (nx != null && !nx.isBlank()) next.merge(c, nx, (a, b) -> a.compareTo(b) >= 0 ? a : b);   // the latest agreed next action
        }
        Set<String> customers = new LinkedHashSet<>(overdue.keySet());
        customers.addAll(disputed.keySet()); customers.addAll(promise.keySet());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String c : customers) {
            long[] o = overdue.getOrDefault(c, new long[2]);
            long dis = disputed.getOrDefault(c, 0L);
            Doc p = promise.get(c);
            if (o[0] <= 0 && dis <= 0 && p == null) continue;
            if (owner != null && !owner.isBlank() && !ownerOf.contains(c)) continue;
            boolean broken = p != null && Data.str(p.data(), "promisedOn").compareTo(asOf.toString()) < 0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("customer", c); m.put("overdue", o[0]); m.put("disputed", dis); m.put("undisputedOverdue", Math.max(0, o[0] - dis)); m.put("openBalance", o[1]);
            m.put("disputes", disputeCount.getOrDefault(c, 0));
            m.put("promiseAmount", p == null ? 0L : Data.lng(p.data(), "amount")); m.put("promiseDate", p == null ? "" : Data.str(p.data(), "promisedOn")); m.put("promiseOverdue", broken ? "YES" : "NO");
            m.put("lastContact", last.getOrDefault(c, "")); m.put("nextAction", next.getOrDefault(c, ""));
            m.put("nextActionDue", next.containsKey(c) && next.get(c).compareTo(asOf.toString()) <= 0 ? "YES" : "NO");
            rows.add(m);
        }
        // first the customers whose promise has lapsed, then by what is overdue and not in dispute
        rows.sort(Comparator.<Map<String, Object>, Integer>comparing(r -> "YES".equals(r.get("promiseOverdue")) ? 0 : 1).thenComparing(r -> -(Long) r.get("undisputedOverdue")).thenComparing(r -> (String) r.get("customer")));
        out.put("rows", rows);
        out.put("totalOverdue", rows.stream().mapToLong(r -> (Long) r.get("overdue")).sum());
        out.put("totalDisputed", rows.stream().mapToLong(r -> (Long) r.get("disputed")).sum());
        return out;
    }
}
