package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import org.springframework.stereotype.Component;

/** CSV import of Cost report definitions (reference data, wave B1): adds records through the same checks and audit as the Admin Console. */
@Component
public class ReportDefImporter extends RefKindImporter {
    public ReportDefImporter(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoB1.REPORT_DEF), "CO_REPORT_DEF", "Cost report definitions", 902); }
}
