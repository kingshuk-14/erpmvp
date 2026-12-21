package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the ledger dimension control per account (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class LedgerDimRuleImporter extends RefKindImporter {
    public LedgerDimRuleImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiLedgerDims.LEDGER_DIM_RULE), "FI_LEDGER_DIM_RULE", "Ledger dimension control per account", 340); }
}
