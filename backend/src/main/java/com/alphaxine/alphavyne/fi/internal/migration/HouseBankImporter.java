package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of house banks (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class HouseBankImporter extends RefKindImporter {
    public HouseBankImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.HOUSE_BANK), "FI_HOUSE_BANK", "House banks", 315); }
}
