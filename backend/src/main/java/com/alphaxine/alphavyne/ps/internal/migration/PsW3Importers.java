package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave W3 Project System reference data. */
public final class PsW3Importers {
    private PsW3Importers() {}

    @Component
    public static class SettlementProfiles extends RefKindImporter {
        public SettlementProfiles(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW3.SETTLEMENT_PROFILE), "PS_SETTLEMENT_PROFILE", "Project settlement profiles", 2100); }
    }

    @Component
    public static class SettlementRules extends RefKindImporter {
        public SettlementRules(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW3.SETTLEMENT_RULE), "PS_SETTLEMENT_RULE", "Project settlement rules", 2101); }
    }
}
