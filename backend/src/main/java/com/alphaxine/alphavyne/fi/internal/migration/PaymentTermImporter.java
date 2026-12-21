package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of payment terms (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class PaymentTermImporter extends RefKindImporter {
    public PaymentTermImporter(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), com.alphaxine.alphavyne.fi.api.FiA1.PAYMENT_TERM), "FI_PAYMENT_TERM", "Payment terms", 310); }
}
