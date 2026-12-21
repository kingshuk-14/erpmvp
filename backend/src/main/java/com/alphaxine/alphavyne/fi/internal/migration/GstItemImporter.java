package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of Item to HSN / SAC (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstItemImporter extends RefKindImporter {
    public GstItemImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_ITEM), "FI_GST_ITEM", "Item to HSN / SAC", 355); }
}
