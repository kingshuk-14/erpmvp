package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.ExternalRiskProvider;
import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Stand-in for an external risk feed: returns the signal the risk team typed in under External risk signals (code = vendor number). It contacts nobody. */
@Component
public class StubExternalRisk implements ExternalRiskProvider {
    private final RecordStores stores;
    public StubExternalRisk(RecordStores stores) { this.stores = stores; }

    @Override public String id() { return "STUB"; }

    @Override
    public Optional<Signal> assess(String vendor) {
        return stores.of("mm").find("ref." + MmMaterialsDocTypes.EXTRISK, vendor).filter(d -> "ACTIVE".equals(d.status())).map(d -> new Signal(Data.lng(d.data(), "score"), Data.str(d.data(), "source"), Data.str(d.data(), "asOf")));
    }
}
