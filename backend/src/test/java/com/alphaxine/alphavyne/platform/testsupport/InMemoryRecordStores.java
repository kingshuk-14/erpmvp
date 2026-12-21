package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test double: one in-memory record table per schema. Deep-copies through JSON so tests see exactly what the database would return. */
public class InMemoryRecordStores implements RecordStores {
    private final Map<String, Store> stores = new LinkedHashMap<>();

    @Override public synchronized RecordStore of(String schema) { return stores.computeIfAbsent(schema, s -> new Store()); }

    @SuppressWarnings("unchecked")
    static Doc copy(Doc d) { return new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(),
            (Map<String, Object>) Json.parse(Json.write(d.data())), d.createdBy(), d.createdAt(), d.updatedBy(), d.updatedAt(), d.version()); }

    static final class Store implements RecordStore {
        private final Map<String, Doc> rows = new LinkedHashMap<>();
        private long seq = 0;

        private static String key(String kind, String number) { return kind + "\u0000" + number; }

        @Override public synchronized Doc insert(Doc d) {
            if (rows.containsKey(key(d.kind(), d.number()))) throw new PlatformException.Conflict(d.kind() + " " + d.number() + " already exists.");
            Doc s = new Doc(++seq, d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), d.data(),
                    d.createdBy(), d.createdAt(), d.updatedBy(), d.updatedAt(), 0);
            rows.put(key(d.kind(), d.number()), copy(s));
            return copy(s);
        }

        @Override public synchronized boolean update(Doc d) {
            Doc cur = rows.get(key(d.kind(), d.number()));
            if (cur == null || cur.id() != d.id() || cur.version() != d.version()) return false;
            rows.put(key(d.kind(), d.number()), copy(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(),
                    d.amount(), d.data(), cur.createdBy(), cur.createdAt(), d.updatedBy(), d.updatedAt(), cur.version() + 1)));
            return true;
        }

        @Override public synchronized Optional<Doc> find(String kind, String number) { return Optional.ofNullable(rows.get(key(kind, number))).map(InMemoryRecordStores::copy); }

        @Override public Optional<Doc> findForUpdate(String kind, String number) { return find(kind, number); }

        @Override public synchronized Doc getOrCreateForUpdate(Doc initial) {
            if (!rows.containsKey(key(initial.kind(), initial.number()))) insert(initial);
            return find(initial.kind(), initial.number()).orElseThrow();
        }

        @Override public synchronized List<Doc> list(Query q) {
            List<Doc> out = new ArrayList<>();
            for (Doc d : rows.values()) {
                if (has(q.kind()) && !q.kind().equals(d.kind())) continue;
                if (has(q.companyCode()) && !q.companyCode().equals(d.companyCode())) continue;
                if (has(q.status()) && !q.status().equals(d.status())) continue;
                if (has(q.partnerId()) && !q.partnerId().equals(d.partnerId())) continue;
                if (has(q.dataKey()) && !String.valueOf(d.data().get(q.dataKey())).equals(q.dataValue())) continue;
                if (has(q.text()) && !(d.number().toLowerCase().contains(q.text().trim().toLowerCase()) || Json.write(d.data()).toLowerCase().contains(q.text().trim().toLowerCase()))) continue;
                out.add(copy(d));
            }
            out.sort(Comparator.comparingLong(Doc::id).reversed());
            int lim = Math.max(1, Math.min(q.limit() <= 0 ? 200 : q.limit(), 5000));
            return out.size() > lim ? new ArrayList<>(out.subList(0, lim)) : out;
        }

        @Override public synchronized int deleteByData(String kind, String dataKey, String dataValue) {
            if (kind == null || kind.isBlank() || kind.startsWith("ref.") || dataKey == null || dataKey.isBlank() || dataValue == null) throw new IllegalArgumentException("Erasure deletes log kinds by one field only.");
            int before = rows.size();
            rows.values().removeIf(d -> kind.equals(d.kind()) && dataValue.equals(String.valueOf(d.data().get(dataKey))));
            return before - rows.size();
        }

        @Override public synchronized int deleteOlderThan(String kind, java.time.Instant cutoff, String onlyStatus) {
            if (kind == null || kind.isBlank() || kind.startsWith("ref.")) throw new IllegalArgumentException("Retention deletes log kinds only.");
            int before = rows.size();
            rows.values().removeIf(d -> kind.equals(d.kind()) && d.createdAt().isBefore(cutoff) && (onlyStatus == null || onlyStatus.isBlank() || onlyStatus.equals(d.status())));
            return before - rows.size();
        }

        private static boolean has(String s) { return s != null && !s.isBlank(); }
    }
}
