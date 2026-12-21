package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import org.springframework.stereotype.Component;

/** CSV import of Project partner roles (reference data, wave B1): adds records through the same checks and audit as the Admin Console. */
@Component
public class PartnerRoleImporter extends RefKindImporter {
    public PartnerRoleImporter(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsB1.PARTNER_ROLE), "PS_PARTNER_ROLE", "Project partner roles", 911); }
}
