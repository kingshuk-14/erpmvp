package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of customer ship-to addresses (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class CustomerShipToImporter extends RefKindImporter {
    public CustomerShipToImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.CUSTOMER_SHIPTO), "FI_CUSTOMER_SHIPTO", "Customer ship-to addresses", 313); }
}
