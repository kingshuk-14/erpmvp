package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test double of the TDS threshold counter (single-threaded: the row lock is proven on PostgreSQL, db-tests/pg-stores.sh PostgresWave8TdsTest). */
public class InMemoryTdsPositionStore implements TdsPositionStore {
    private final Map<String, Row> rows = new LinkedHashMap<>();

    private static String key(String c, String p, String d, String code, String y) { return c + "|" + p + "|" + d + "|" + code + "|" + y; }

    @Override public Row lock(String c, String p, String d, String code, String y) {
        return rows.computeIfAbsent(key(c, p, d, code, y), k -> new Row(c, p, d, code, y, 0, 0, 0, 0));
    }

    @Override public Optional<Row> find(String c, String p, String d, String code, String y) { return Optional.ofNullable(rows.get(key(c, p, d, code, y))); }

    @Override public boolean add(String c, String p, String d, String code, String y, long baseDelta, long deductedDelta, long certDelta) {
        Row r = rows.get(key(c, p, d, code, y));
        if (r == null) return false;
        if (r.ytdBaseMinor() + baseDelta < 0 || r.ytdDeductedMinor() + deductedDelta < 0 || r.certBaseMinor() + certDelta < 0) throw new IllegalStateException("negative TDS position (the database CHECK refuses this too)");
        rows.put(key(c, p, d, code, y), new Row(c, p, d, code, y, r.ytdBaseMinor() + baseDelta, r.ytdDeductedMinor() + deductedDelta, r.certBaseMinor() + certDelta, r.version() + 1));
        return true;
    }

    @Override public List<Row> list(String c, String y, String party) {
        return rows.values().stream().filter(r -> r.companyCode().equals(c) && r.taxYear().equals(y) && (party == null || r.party().equals(party)))
                .sorted(Comparator.comparing(Row::party).thenComparing(Row::direction).thenComparing(Row::code)).toList();
    }
}
