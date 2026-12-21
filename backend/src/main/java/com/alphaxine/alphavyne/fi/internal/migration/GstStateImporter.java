package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of GST state codes (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstStateImporter extends RefKindImporter {
    public GstStateImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_STATE), "FI_GST_STATE", "GST state codes", 350); }
}
