package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W3 Materials configuration. */
public final class MmW3Importers {
    private MmW3Importers() {}

    private static RefKind kind(String k) { return MmW3.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class MovementTypes extends RefKindImporter { public MovementTypes(ReferenceApi refs) { super(refs, kind(MmW3.MOVEMENT_TYPE), "MM_MOVEMENT_TYPE", "Catalogue movement types", 1220); } }
    @Component public static class ReasonCodes extends RefKindImporter { public ReasonCodes(ReferenceApi refs) { super(refs, kind(MmW3.REASON_CODE), "MM_REASON_CODE", "Movement and revaluation reason codes", 1221); } }
}
