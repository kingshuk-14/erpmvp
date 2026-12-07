package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.config.internal.ConfigItem;
import com.alphaxine.alphavyne.platform.config.internal.ConfigStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Enforces the same one-ACTIVE / one-DRAFT-per-(key,scope) rule as the partial unique indexes. */
public class InMemoryConfigStore implements ConfigStore {
    private final List<ConfigItem> items = new ArrayList<>();

    private static boolean same(ConfigItem i, String k, String s) { return i.key().equals(k) && i.scope().equals(s); }

    @Override public synchronized List<ConfigItem> history(String k, String s) { return items.stream().filter(i -> same(i, k, s)).sorted(Comparator.comparingInt(ConfigItem::version).reversed()).toList(); }
    @Override public synchronized List<ConfigItem> current() { return items.stream().filter(i -> i.status().equals(ConfigItem.ACTIVE) || i.status().equals(ConfigItem.DRAFT)).toList(); }
    @Override public synchronized Optional<ConfigItem> active(String k, String s) { return items.stream().filter(i -> same(i, k, s) && i.status().equals(ConfigItem.ACTIVE)).findFirst(); }
    @Override public synchronized Optional<ConfigItem> draft(String k, String s) { return items.stream().filter(i -> same(i, k, s) && i.status().equals(ConfigItem.DRAFT)).findFirst(); }
    @Override public synchronized int maxVersion(String k, String s) { return items.stream().filter(i -> same(i, k, s)).mapToInt(ConfigItem::version).max().orElse(0); }
    @Override public synchronized void insert(ConfigItem i) {
        if (i.status().equals(ConfigItem.DRAFT) && draft(i.key(), i.scope()).isPresent()) throw new IllegalStateException("one_draft index violated");
        items.add(i);
    }
    @Override public synchronized void setStatus(String k, String s, int v, String status, String by, Instant at) {
        for (int n = 0; n < items.size(); n++) {
            ConfigItem i = items.get(n);
            if (!same(i, k, s) || i.version() != v) continue;
            if (status.equals(ConfigItem.ACTIVE) && active(k, s).isPresent()) throw new IllegalStateException("one_active index violated");
            items.set(n, new ConfigItem(i.key(), i.scope(), i.version(), status, i.value(), i.comment(), i.createdBy(), i.createdAt(), by, at));
            return;
        }
    }
}
