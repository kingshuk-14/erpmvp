package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W1 sales data: sales organisations, channels, divisions, offices and areas, customer sales data, document types, texts, incompletion rules, authorisations, customer-material and material sales data. Order numbers 1120 to 1139. */
public final class SdW1Importers {
    private SdW1Importers() {}

    static com.alphaxine.alphavyne.platform.records.api.RefKind kind(String kind) { return SdW1.refKinds().stream().filter(r -> r.kind().equals(kind)).findFirst().orElseThrow(); }

    @Component public static class SalesOrgs extends RefKindImporter { public SalesOrgs(ReferenceApi refs) { super(refs, kind(SdW1.SALES_ORG), "SD_SALES_ORG", "Sales organisations", 1120); } }
    @Component public static class Channels extends RefKindImporter { public Channels(ReferenceApi refs) { super(refs, kind(SdW1.DIST_CHANNEL), "SD_DIST_CHANNEL", "Distribution channels", 1121); } }
    @Component public static class Divisions extends RefKindImporter { public Divisions(ReferenceApi refs) { super(refs, kind(SdW1.DIVISION), "SD_DIVISION", "Divisions", 1122); } }
    @Component public static class Offices extends RefKindImporter { public Offices(ReferenceApi refs) { super(refs, kind(SdW1.SALES_OFFICE), "SD_SALES_OFFICE", "Sales offices", 1123); } }
    @Component public static class Areas extends RefKindImporter { public Areas(ReferenceApi refs) { super(refs, kind(SdW1.SALES_AREA), "SD_SALES_AREA", "Sales areas", 1124); } }
    @Component public static class CustomerSales extends RefKindImporter { public CustomerSales(ReferenceApi refs) { super(refs, kind(SdW1.CUSTOMER_SALES), "SD_CUSTOMER_SALES", "Customer sales data", 1125); } }
    @Component public static class DocTypes extends RefKindImporter { public DocTypes(ReferenceApi refs) { super(refs, kind(SdW1.SALES_DOC_TYPE), "SD_DOC_TYPE", "Sales document types", 1126); } }
    @Component public static class Texts extends RefKindImporter { public Texts(ReferenceApi refs) { super(refs, kind(SdW1.SD_TEXT), "SD_TEXT", "Standard texts", 1127); } }
    @Component public static class Incompletion extends RefKindImporter { public Incompletion(ReferenceApi refs) { super(refs, kind(SdW1.INCOMPLETION), "SD_INCOMPLETION", "Incompletion rules", 1128); } }
    @Component public static class Auths extends RefKindImporter { public Auths(ReferenceApi refs) { super(refs, kind(SdW1.SD_AUTH), "SD_AUTH", "Sales authorisations", 1129); } }
    @Component public static class CustMat extends RefKindImporter { public CustMat(ReferenceApi refs) { super(refs, kind(SdW1.CUSTMAT), "SD_CUSTMAT", "Customer-material information", 1130); } }
    @Component public static class MatSales extends RefKindImporter { public MatSales(ReferenceApi refs) { super(refs, kind(SdW1.MATSALES), "SD_MATSALES", "Material sales data", 1131); } }
}
