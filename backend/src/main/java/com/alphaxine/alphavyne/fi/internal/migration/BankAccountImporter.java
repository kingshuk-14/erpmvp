package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of bank accounts (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class BankAccountImporter extends RefKindImporter {
    public BankAccountImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.BANK_ACCOUNT), "FI_BANK_ACCOUNT", "Bank accounts", 316); }
}
