package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave B2 Finance reference data (G/L budget, cheque lots). */
public final class FiB2Importers {
    private FiB2Importers() {}

    @Component public static class GlBudget extends RefKindImporter { public GlBudget(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB2.GL_BUDGET), "FI_GL_BUDGET", "G/L budget per account and year", 380); } }

    @Component public static class ChequeLots extends RefKindImporter { public ChequeLots(ReferenceApi refs) { super(refs, kindOf(new FiDocTypes(), FiB2.CHEQUE_LOT), "FI_CHEQUE_LOT", "Cheque lots", 381); } }
}
