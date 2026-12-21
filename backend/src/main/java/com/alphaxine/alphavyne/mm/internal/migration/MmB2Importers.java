package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV importers of the wave B2 purchasing master data (reference kinds): they add records through the same checks and audit as the Admin Console. */
public final class MmB2Importers {
    private MmB2Importers() {}

    @Component
    public static class MatgroupImporter extends RefKindImporter {
        public MatgroupImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.MATGROUP), "MM_MATGROUP", "Material groups", 70); }
    }

    @Component
    public static class PurchOrgImporter extends RefKindImporter {
        public PurchOrgImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.PURCH_ORG), "MM_PURCH_ORG", "Purchasing organisations", 71); }
    }

    @Component
    public static class PurchGroupImporter extends RefKindImporter {
        public PurchGroupImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.PURCH_GROUP), "MM_PURCH_GROUP", "Purchasing groups", 72); }
    }

    @Component
    public static class MatpurchImporter extends RefKindImporter {
        public MatpurchImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.MATPURCH), "MM_MATPURCH", "Purchasing view of materials", 73); }
    }

    @Component
    public static class VendorContactImporter extends RefKindImporter {
        public VendorContactImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.VENDOR_CONTACT), "MM_VENDOR_CONTACT", "Vendor contacts and addresses", 74); }
    }

    @Component
    public static class SourceListImporter extends RefKindImporter {
        public SourceListImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.SOURCE_LIST), "MM_SOURCE_LIST", "Source list", 75); }
    }

    @Component
    public static class ReleaseRuleImporter extends RefKindImporter {
        public ReleaseRuleImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.RELEASE_RULE), "MM_RELEASE_RULE", "Release rules", 76); }
    }

    @Component
    public static class AuthLimitImporter extends RefKindImporter {
        public AuthLimitImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.AUTH_LIMIT), "MM_AUTH_LIMIT", "Authorisation limits", 77); }
    }

    @Component
    public static class ToleranceKeyImporter extends RefKindImporter {
        public ToleranceKeyImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.TOLERANCE_KEY), "MM_TOLERANCE_KEY", "Invoice tolerance keys", 78); }
    }

    @Component
    public static class VendorTermsImporter extends RefKindImporter {
        public VendorTermsImporter(ReferenceApi refs) { super(refs, kindOf(new MmDocTypes(), MmB2Types.VENDOR_TERMS), "MM_VENDOR_TERMS", "Vendor standard terms", 79); }
    }
}
