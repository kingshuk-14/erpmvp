package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of customer finance data (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CustomerFiImporter extends RefKindImporter {
    public CustomerFiImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.CUSTOMER_FI), "FI_CUSTOMER_DATA", "Customer finance data", 312); }
}
