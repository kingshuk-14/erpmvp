package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdW3;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W3 Sales configuration. */
public final class SdW3Importers {
    private SdW3Importers() {}

    private static RefKind kind(String k) { return SdW3.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class CopyControl extends RefKindImporter { public CopyControl(ReferenceApi refs) { super(refs, kind(SdW3.COPY_CONTROL), "SD_COPY_CONTROL", "Copy control rules", 1200); } }
    @Component public static class CheckGroups extends RefKindImporter { public CheckGroups(ReferenceApi refs) { super(refs, kind(SdW3.CHECK_GROUP), "SD_CHECK_GROUP", "Availability checking groups", 1201); } }
    @Component public static class Packaging extends RefKindImporter { public Packaging(ReferenceApi refs) { super(refs, kind(SdW3.PACKAGING), "SD_PACKAGING", "Packaging materials", 1202); } }
    @Component public static class Tracking extends RefKindImporter { public Tracking(ReferenceApi refs) { super(refs, kind(SdW3.TRACKING), "SD_MAT_TRACKING", "Batch and serial control of materials", 1203); } }
    @Component public static class VariantChars extends RefKindImporter { public VariantChars(ReferenceApi refs) { super(refs, kind(SdW3.VARIANT_CHAR), "SD_VARIANT_CHAR", "Product characteristics", 1204); } }
    @Component public static class VariantRules extends RefKindImporter { public VariantRules(ReferenceApi refs) { super(refs, kind(SdW3.VARIANT_RULE), "SD_VARIANT_RULE", "Configuration rules", 1205); } }
}
