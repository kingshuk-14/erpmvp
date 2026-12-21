package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of GST data of customers and vendors (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstPartyImporter extends RefKindImporter {
    public GstPartyImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_PARTY), "FI_GST_PARTY", "GST data of customers and vendors", 352); }
}
