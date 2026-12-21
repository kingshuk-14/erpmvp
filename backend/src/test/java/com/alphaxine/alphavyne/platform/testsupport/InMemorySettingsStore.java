package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.iam.internal.SettingsStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Test double of iam.user_setting. */
@Component
public class InMemorySettingsStore implements SettingsStore {
    private final Map<Long, Setting> rows = new LinkedHashMap<>();
    private long seq;

    @Override public synchronized List<Setting> visible(String userId, String kind) {
        List<Setting> out = new ArrayList<>();
        for (Setting s : rows.values()) if (s.kind().equals(kind) && (s.userId().equals(userId) || s.shared())) out.add(s);
        out.sort(Comparator.comparing(Setting::name).thenComparingLong(Setting::id));
        return out;
    }

    @Override public synchronized Optional<Setting> find(String userId, String kind, String name) {
        return rows.values().stream().filter(s -> s.userId().equals(userId) && s.kind().equals(kind) && s.name().equals(name)).findFirst();
    }

    @Override public synchronized Optional<Setting> findById(long id) { return Optional.ofNullable(rows.get(id)); }

    @Override public synchronized Setting save(String userId, String kind, String name, String dataJson, boolean shared, Instant at) {
        long id = find(userId, kind, name).map(Setting::id).orElse(++seq);
        Setting s = new Setting(id, userId, kind, name, dataJson, shared, at);
        rows.put(id, s);
        return s;
    }

    @Override public synchronized boolean delete(long id) { return rows.remove(id) != null; }
}
