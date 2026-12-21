package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import org.springframework.stereotype.Component;

/** CSV import of Overhead rates (reference data, wave B1): adds records through the same checks and audit as the Admin Console. */
@Component
public class OverheadRateImporter extends RefKindImporter {
    public OverheadRateImporter(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsB1.OVERHEAD_RATE), "PS_OVERHEAD_RATE", "Overhead rates", 912); }
}
