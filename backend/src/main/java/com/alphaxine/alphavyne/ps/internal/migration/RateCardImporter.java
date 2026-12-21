package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import org.springframework.stereotype.Component;

/** CSV import of billing rate cards (reference data) through the same checks and audit as the Admin Console. */
@Component
public class RateCardImporter extends RefKindImporter {
    public RateCardImporter(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsRevenue.RATE_CARD), "PS_RATE_CARD", "Billing rate cards", 346); }
}
