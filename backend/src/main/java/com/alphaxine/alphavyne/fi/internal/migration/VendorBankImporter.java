package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiA2Pay;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of vendor bank accounts. With four-eyes control on, imported records are UNVERIFIED: a second person must apply a vendor bank change request for each before it can be paid (A-1302). */
@Component
public class VendorBankImporter extends RefKindImporter {
    public VendorBankImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiA2Pay.VENDOR_BANK), "FI_VENDOR_BANK", "Vendor bank accounts", 312); }
}
