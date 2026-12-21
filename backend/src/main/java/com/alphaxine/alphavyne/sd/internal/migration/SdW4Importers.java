package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdW4;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W4 Sales configuration. */
public final class SdW4Importers {
    private SdW4Importers() {}

    private static RefKind kind(String k) { return SdW4.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class ItemCategories extends RefKindImporter { public ItemCategories(ReferenceApi refs) { super(refs, kind(SdW4.ITEM_CATEGORY), "SD_ITEM_CATEGORY", "Item categories", 1206); } }
}
