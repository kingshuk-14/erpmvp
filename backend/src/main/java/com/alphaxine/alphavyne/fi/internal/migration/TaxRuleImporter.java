package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of Tax rules (rates with validity) (A-1303), reference data: adds records through the same checks and audit as the Admin Console. */
@Component
public class TaxRuleImporter extends RefKindImporter {
    public TaxRuleImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiTax.TAX_RULE), "FI_TAX_RULE", "Tax rules (rates with validity)", 360); }
}
