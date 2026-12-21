package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import org.springframework.stereotype.Component;

/** CSV import of memo reasons (reference data) through the same checks and audit as the Admin Console. */
@Component
public class MemoReasonImporter extends RefKindImporter {
    public MemoReasonImporter(ReferenceApi refs) { super(refs, kindOf(new SdDocTypes(), SdRevenue.MEMO_REASON), "SD_MEMO_REASON", "Credit and debit memo reasons", 361); }
}
