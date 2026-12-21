package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W4 Materials configuration. */
public final class MmW4Importers {
    private MmW4Importers() {}

    private static RefKind kind(String k) { return MmW4.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class MaterialExt extends RefKindImporter { public MaterialExt(ReferenceApi refs) { super(refs, kind(MmW4.MATERIAL_EXT), "MM_MATERIAL_EXT", "Material master extension", 1250); } }
    @Component public static class ServiceMaster extends RefKindImporter { public ServiceMaster(ReferenceApi refs) { super(refs, kind(MmW4.SERVICE_MASTER), "MM_SERVICE_MASTER", "Service master", 1251); } }
    @Component public static class ErsVendors extends RefKindImporter { public ErsVendors(ReferenceApi refs) { super(refs, kind(MmW4.ERS_VENDOR), "MM_ERS_VENDOR", "Evaluated receipt settlement vendors", 1252); } }
    @Component public static class RevalBasis extends RefKindImporter { public RevalBasis(ReferenceApi refs) { super(refs, kind(MmW4.REVAL_BASIS), "MM_REVAL_BASIS", "Revaluation reference prices", 1253); } }
}
