package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of Place-of-supply rules (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstPosRuleImporter extends RefKindImporter {
    public GstPosRuleImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_POS_RULE), "FI_GST_POS_RULE", "Place-of-supply rules", 356); }
}
