package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave B1 posting-control records (reference data), through the same checks and audit as the Admin Console. */
public final class PostingControlImporters {
    private PostingControlImporters() {}

    @Component public static class PeriodRules extends RefKindImporter { public PeriodRules(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB1.POSTING_PERIOD_RULE), "FI_POSTING_PERIOD_RULE", "Posting windows per account type", 350); } }

    @Component public static class ReconAccounts extends RefKindImporter { public ReconAccounts(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB1.RECON_ACCOUNT), "FI_RECON_ACCOUNT", "Reconciliation accounts", 351); } }

    @Component public static class Limits extends RefKindImporter { public Limits(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB1.POSTING_LIMIT), "FI_POSTING_LIMIT", "Posting limits", 352); } }

    @Component public static class FieldStatus extends RefKindImporter { public FieldStatus(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB1.FIELD_STATUS), "FI_FIELD_STATUS", "Field status per account", 353); } }

    @Component public static class ReversalReasons extends RefKindImporter { public ReversalReasons(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB1.REVERSAL_REASON), "FI_REVERSAL_REASON", "Reversal reasons", 354); } }
}
