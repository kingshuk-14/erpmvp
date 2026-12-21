package com.alphaxine.alphavyne.pp.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import org.springframework.stereotype.Component;

/** CSV imports of production planning master data (PP #13): MRP parameters and plant-level MRP data, capacity profiles, production versions, labour pools and tools, work-centre resources, holidays. */
public final class PpW4Importers {
    private PpW4Importers() {}

    private static RefKind kind(String k) { return new PpDocTypes().refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class MrpParams extends RefKindImporter { public MrpParams(ReferenceApi refs) { super(refs, kind(PpDocTypes.MRP_PARAM), "PP_MRP_PARAM", "MRP parameters of products", 2470); } }
    @Component public static class MrpData extends RefKindImporter { public MrpData(ReferenceApi refs) { super(refs, kind(PpDocTypes.MRPDATA), "PP_MRPDATA", "Plant-level MRP data", 2471); } }
    @Component public static class WcCapacity extends RefKindImporter { public WcCapacity(ReferenceApi refs) { super(refs, kind(PpDocTypes.WC_CAPACITY), "PP_WC_CAPACITY", "Work-centre capacity profiles", 2472); } }
    @Component public static class ProdVersions extends RefKindImporter { public ProdVersions(ReferenceApi refs) { super(refs, kind(PpDocTypes.PRODVERSION), "PP_PRODVERSION", "Production versions", 2473); } }
    @Component public static class Resources extends RefKindImporter { public Resources(ReferenceApi refs) { super(refs, kind(PpDocTypes.PP_RESOURCE), "PP_RESOURCE", "Labour pools and tools", 2474); } }
    @Component public static class WcResources extends RefKindImporter { public WcResources(ReferenceApi refs) { super(refs, kind(PpDocTypes.WC_RESOURCE), "PP_WC_RESOURCE", "Resources needed by work centres", 2475); } }
    @Component public static class Holidays extends RefKindImporter { public Holidays(ReferenceApi refs) { super(refs, kind(PpDocTypes.SHOP_HOLIDAY), "PP_SHOP_HOLIDAY", "Plant holidays", 2476); } }
}
