package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 2 Finance reference data. */
public final class FiW2Importers {
    private FiW2Importers() {}

    @Component public static class ReportDefs extends RefKindImporter { public ReportDefs(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.REPORT_DEF), "FI_REPORT_DEF", "Saved reports (report writer)", 1910); } }

    @Component public static class FunctionalAreas extends RefKindImporter { public FunctionalAreas(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.FUNCTIONAL_AREA_MAP), "FI_FUNCTIONAL_AREA_MAP", "Functional area map", 1911); } }

    @Component
    public static class AssetCounts extends RefKindImporter {
        public AssetCounts(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.ASSET_COUNT), "FI_ASSET_COUNT", "Counts of fixed assets in a physical inventory", 1912); }
    }

    @Component
    public static class EclRates extends RefKindImporter {
        public EclRates(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.ECL_RATE), "FI_ECL_RATE", "Expected credit loss provision matrix", 1913); }
    }

    @Component
    public static class ReportPacks extends RefKindImporter {
        public ReportPacks(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.REPORT_PACK), "FI_REPORT_PACK", "Report packs", 1914); }
    }

    @Component
    public static class AssetGroups extends RefKindImporter {
        public AssetGroups(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW2.ASSET_GROUP), "FI_ASSET_GROUP", "Group assets", 1915); }
    }
}
