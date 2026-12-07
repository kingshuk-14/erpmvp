package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.org.internal.OrgStore;
import com.alphaxine.alphavyne.platform.org.internal.OrgUnit;
import com.alphaxine.alphavyne.platform.org.internal.OrgUnitType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class InMemoryOrgStore implements OrgStore {
    private final List<OrgUnit> units = new ArrayList<>();

    @Override public synchronized List<OrgUnit> list(OrgUnitType t) { return units.stream().filter(u -> u.type() == t).sorted(Comparator.comparing(OrgUnit::key)).toList(); }
    @Override public synchronized Optional<OrgUnit> find(OrgUnitType t, String key) { return units.stream().filter(u -> u.type() == t && u.key().equals(key)).findFirst(); }
    @Override public synchronized void insert(OrgUnit u) {
        if (find(u.type(), u.key()).isPresent()) throw new IllegalStateException("duplicate key");
        units.add(u);
    }
    @Override public synchronized void update(OrgUnit u) {
        for (int i = 0; i < units.size(); i++) if (units.get(i).type() == u.type() && units.get(i).key().equals(u.key())) { units.set(i, u); return; }
    }
    @Override public synchronized boolean hasActiveChildren(OrgUnitType t, String key) {
        return units.stream().anyMatch(u -> u.active() && switch (t) {
            case COMPANY_CODE -> u.type() != OrgUnitType.COMPANY_CODE && u.type() != OrgUnitType.STORAGE_LOCATION && key.equals(u.parentCode());
            case PLANT -> u.type() == OrgUnitType.STORAGE_LOCATION && key.equals(u.parentCode());
            default -> false;
        });
    }
}
