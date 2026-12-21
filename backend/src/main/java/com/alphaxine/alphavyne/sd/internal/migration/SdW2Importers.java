package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdW2;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W2 Sales configuration: commission plans. */
public final class SdW2Importers {
    private SdW2Importers() {}

    @Component public static class CommissionPlans extends RefKindImporter {
        public CommissionPlans(ReferenceApi refs) { super(refs, SdW2.refKinds().get(0), "SD_COMMISSION_PLAN", "Commission plans", 1132); }
    }
}
