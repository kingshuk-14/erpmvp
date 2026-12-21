package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the gap wave 1 Finance reference data (report schedules). */
public final class FiW1Importers {
    private FiW1Importers() {}

    @Component public static class ReportSchedules extends RefKindImporter { public ReportSchedules(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW1.REPORT_SCHEDULE), "FI_REPORT_SCHEDULE", "Report schedules (e-mailed reports)", 382); } }

    @Component public static class IcResolutions extends RefKindImporter { public IcResolutions(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW1.IC_RESOLUTION), "FI_IC_RESOLUTION", "Intercompany difference resolutions", 383); } }

    @Component public static class AccountControls extends RefKindImporter { public AccountControls(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW1.ACCOUNT_CONTROL), "FI_ACCOUNT_CONTROL", "Accounts blocked for posting or marked for deletion", 384); } }

    @Component public static class AccountGroups extends RefKindImporter { public AccountGroups(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiW1.ACCOUNT_GROUP), "FI_ACCOUNT_GROUP", "Account groups (number interval and type)", 385); } }
}
