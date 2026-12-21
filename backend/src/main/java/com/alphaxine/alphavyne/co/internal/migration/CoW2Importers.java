package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 2 Controlling reference data. */
public final class CoW2Importers {
    private CoW2Importers() {}

    @Component
    public static class SettlementRules extends RefKindImporter {
        public SettlementRules(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoW2.SETTLEMENT_RULE), "CO_SETTLEMENT_RULE", "Settlement rules of internal orders", 1904); }
    }

    @Component
    public static class Areas extends RefKindImporter {
        public Areas(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoW2.AREA), "CO_AREA", "Controlling areas", 1905); }
    }
}
