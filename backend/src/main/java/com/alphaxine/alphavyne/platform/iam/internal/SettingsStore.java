package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence of per-user settings, saved views and dashboard layouts (iam V6). */
public interface SettingsStore {
    record Setting(long id, String userId, String kind, String name, String data, boolean shared, Instant updatedAt) {}

    /** The user's own rows of a kind plus every shared row of that kind, name order. */
    List<Setting> visible(String userId, String kind);

    Optional<Setting> find(String userId, String kind, String name);

    Optional<Setting> findById(long id);

    /** Inserts or replaces the row (user, kind, name). */
    Setting save(String userId, String kind, String name, String dataJson, boolean shared, Instant at);

    boolean delete(long id);
}
