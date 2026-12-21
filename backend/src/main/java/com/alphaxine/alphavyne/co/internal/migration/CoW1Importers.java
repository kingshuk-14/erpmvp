package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 1 Controlling reference data (scheduled period-end runs). */
public final class CoW1Importers {
    private CoW1Importers() {}

    @Component
    public static class ScheduledRuns extends RefKindImporter {
        public ScheduledRuns(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoW1.SCHEDULED_RUN), "CO_SCHEDULED_RUN", "Scheduled period-end runs (allocation sequences, costing runs)", 960); }
    }

    @Component
    public static class PaTargets extends RefKindImporter {
        public PaTargets(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoW1.PA_TARGET), "CO_PA_TARGET", "Revenue and margin targets", 962); }
    }
}
