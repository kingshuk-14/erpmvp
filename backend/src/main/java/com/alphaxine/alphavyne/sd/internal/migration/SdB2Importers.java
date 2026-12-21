package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import org.springframework.stereotype.Component;

/** CSV imports of the wave B2 Sales reference data. */
public final class SdB2Importers {
    private SdB2Importers() {}

    @Component public static class Reasons extends RefKindImporter { public Reasons(ReferenceApi refs) { super(refs, kindOf(new SdDocTypes(), SdB2.REASON), "SD_REASON", "Sales reason codes", 395); } }

    @Component public static class CustomerGroups extends RefKindImporter { public CustomerGroups(ReferenceApi refs) { super(refs, kindOf(new SdDocTypes(), SdB2.CUSTOMER_GROUP), "SD_CUSTOMER_GROUP", "Customer price groups", 396); } }
}
