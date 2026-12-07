package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.qm.api.ProductionOperationLookup;
import org.springframework.stereotype.Component;

/** Answers Quality Management's question whether a production order and its operation exist (vision results name both). */
@Component
public class ProductionOperationFacts implements ProductionOperationLookup {
    private final RecordStores stores;

    public ProductionOperationFacts(RecordStores stores) { this.stores = stores; }

    @Override public boolean orderExists(String productionOrder) { return stores.of("pp").find(PpDocTypes.PRODORDER, productionOrder).isPresent(); }

    @Override public boolean hasOperation(String productionOrder, String operation) {
        Doc o = stores.of("pp").find(PpDocTypes.PRODORDER, productionOrder).orElse(null);
        if (o == null || !(o.data().get("operations") instanceof java.util.List<?> ops)) return false;
        for (Object x : ops) if (x instanceof java.util.Map<?, ?> m && operation.equals(String.valueOf(Data.lng(Data.mapOf("v", m.get("no")), "v")))) return true;
        return false;
    }
}
