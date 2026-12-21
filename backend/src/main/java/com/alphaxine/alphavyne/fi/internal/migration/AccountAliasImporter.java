package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of account number aliases (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class AccountAliasImporter extends RefKindImporter {
    public AccountAliasImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.ACCOUNT_ALIAS), "FI_ACCOUNT_ALIAS", "Account number aliases", 314); }
}
