package com.alphaxine.alphavyne.platform.org.internal;

import java.util.List;
import java.util.Optional;

public interface OrgStore {
    List<OrgUnit> list(OrgUnitType type);

    Optional<OrgUnit> find(OrgUnitType type, String key);

    void insert(OrgUnit u);

    /** Updates name, country (company code / plant) and active flag. */
    void update(OrgUnit u);

    /** True if an active unit still hangs below this one (plants / cost centres / profit centres / storage locations). */
    boolean hasActiveChildren(OrgUnitType type, String key);
}
