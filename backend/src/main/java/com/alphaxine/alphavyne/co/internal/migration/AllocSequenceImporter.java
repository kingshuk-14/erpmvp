package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of allocation sequences (reference data): adds records through the same checks and audit as the Admin Console. */
@Component
public class AllocSequenceImporter extends RefKindImporter {
    public AllocSequenceImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoA1.ALLOC_SEQUENCE), "CO_ALLOC_SEQUENCE", "Allocation sequences", 336); }
}
