package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of HSN / SAC rate table (tax code per HSN) (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstHsnTaxImporter extends RefKindImporter {
    public GstHsnTaxImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_HSN_TAX), "FI_GST_HSN_TAX", "HSN / SAC rate table (tax code per HSN)", 354); }
}
