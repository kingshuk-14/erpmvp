package com.alphaxine.alphavyne.qm.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import org.springframework.stereotype.Component;

/** CSV imports of the quality master data of gap wave 4 (QM #62): master characteristics, methods, catalog codes, product families and their materials. */
public final class QmW4Importers {
    private QmW4Importers() {}

    private static RefKind kind(String k) { return new QmDocTypes().refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class MasterChars extends RefKindImporter { public MasterChars(ReferenceApi refs) { super(refs, kind(QmDocTypes.MASTERCHAR), "QM_MASTERCHAR", "Master inspection characteristics", 2460); } }
    @Component public static class Methods extends RefKindImporter { public Methods(ReferenceApi refs) { super(refs, kind(QmDocTypes.METHOD), "QM_METHOD", "Inspection methods", 2461); } }
    @Component public static class Catalog extends RefKindImporter { public Catalog(ReferenceApi refs) { super(refs, kind(QmDocTypes.CATALOG), "QM_CATALOG", "Quality catalog codes", 2462); } }
    @Component public static class Families extends RefKindImporter { public Families(ReferenceApi refs) { super(refs, kind(QmDocTypes.FAMILY), "QM_FAMILY", "Quality product families", 2463); } }
    @Component public static class FamilyItems extends RefKindImporter { public FamilyItems(ReferenceApi refs) { super(refs, kind(QmDocTypes.FAMILY_ITEM), "QM_FAMILY_ITEM", "Materials of quality product families", 2464); } }
}
