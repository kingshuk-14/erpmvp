package com.alphaxine.alphavyne.pm.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.pm.api.PmW4;
import org.springframework.stereotype.Component;

/** CSV imports of the Plant Maintenance master data added in wave W4 (PM-R14). Equipment and functional-location headers load through the generic DOC_DRAFT importer. */
public final class PmW4Importers {
    private PmW4Importers() {}

    private static RefKind kind(String k) { return PmW4.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class WorkCentres extends RefKindImporter { public WorkCentres(ReferenceApi refs) { super(refs, kind(PmW4.WORKCENTRE), "PM_WORKCENTRE", "Maintenance work centres", 1300); } }
    @Component public static class PlannerGroups extends RefKindImporter { public PlannerGroups(ReferenceApi refs) { super(refs, kind(PmW4.PLANNER_GROUP), "PM_PLANNER_GROUP", "Maintenance planner groups", 1301); } }
    @Component public static class Catalogs extends RefKindImporter { public Catalogs(ReferenceApi refs) { super(refs, kind(PmW4.CATALOG), "PM_CATALOG", "Maintenance catalogues and code groups", 1302); } }
    @Component public static class Categories extends RefKindImporter { public Categories(ReferenceApi refs) { super(refs, kind(PmW4.CATEGORY), "PM_EQUIP_CATEGORY", "Equipment categories", 1303); } }
    @Component public static class Classes extends RefKindImporter { public Classes(ReferenceApi refs) { super(refs, kind(PmW4.EQUIP_CLASS), "PM_EQUIP_CLASS", "Equipment classes and characteristics", 1304); } }
}
