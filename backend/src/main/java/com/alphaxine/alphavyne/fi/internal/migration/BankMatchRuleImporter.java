package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of bank statement matching rules (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class BankMatchRuleImporter extends RefKindImporter {
    public BankMatchRuleImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.BANK_MATCH_RULE), "FI_BANK_MATCH_RULE", "Bank statement matching rules", 317); }
}
