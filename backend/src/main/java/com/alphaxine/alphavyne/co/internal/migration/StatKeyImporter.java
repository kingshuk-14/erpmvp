package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of statistical key figures (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class StatKeyImporter extends RefKindImporter {
    public StatKeyImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoA1.STAT_KEY), "CO_STAT_KEY", "Statistical key figures", 335); }
}
