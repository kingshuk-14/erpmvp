package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of GST registrations (business places) (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class GstRegistrationImporter extends RefKindImporter {
    public GstRegistrationImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiGst.GST_REGISTRATION), "FI_GST_REGISTRATION", "GST registrations (business places)", 351); }
}
