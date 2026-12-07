package com.alphaxine.alphavyne.platform.config.internal;

import java.util.List;
import java.util.Optional;

public interface ConfigStore {
    /** All versions of one (key, scope), newest first. */
    List<ConfigItem> history(String key, String scope);

    /** Every ACTIVE and DRAFT item. */
    List<ConfigItem> current();

    Optional<ConfigItem> active(String key, String scope);

    Optional<ConfigItem> draft(String key, String scope);

    int maxVersion(String key, String scope);

    void insert(ConfigItem item);

    /** Moves an item to a new status (and sets activation fields when given). Value/identity never change. */
    void setStatus(String key, String scope, int version, String status, String activatedBy, java.time.Instant activatedAt);
}
