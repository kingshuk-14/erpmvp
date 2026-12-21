package com.alphaxine.alphavyne.crm.internal.migration;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W1 CRM data: industries, territories, canned replies, automation rules, contact-to-account links, installed assets and knowledge articles. */
public final class CrmW1Importers {
    private CrmW1Importers() {}

    @Component public static class Industries extends RefKindImporter { public Industries(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW1.INDUSTRY), "CRM_INDUSTRY", "Industries", 1100); } }

    @Component public static class Territories extends RefKindImporter { public Territories(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW1.TERRITORY), "CRM_TERRITORY", "Territories", 1101); } }

    @Component public static class CannedReplies extends RefKindImporter { public CannedReplies(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW1.CANNED_REPLY), "CRM_CANNED_REPLY", "Canned replies", 1102); } }

    @Component public static class AutomationRules extends RefKindImporter { public AutomationRules(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW1.AUTOMATION_RULE), "CRM_AUTOMATION_RULE", "Automation rules", 1103); } }

    @Component
    public static class ContactLinks extends CrmImporters.Base {
        public ContactLinks(DocEngine e, MasterDataDirectory md) { super(e, md); }
        @Override public String code() { return "CRM_CONTACT_LINK"; }
        @Override public String title() { return "Contact links (a contact at another account)"; }
        @Override public String description() { return "One row per contact and account. The contact is a CRM contact number or its legacy id from the CRM_CONTACT import; the customer is a business partner number or legacy id. One primary contact per account."; }
        @Override public String permission() { return CrmW1.P_IMPORT_CONTACT_LINK; }
        @Override public int order() { return 1110; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "CL-1"), ImportColumn.req("contact", "Contact", "Contact number or legacy id", "CT-000001"), ImportColumn.req("customer", "Customer", "Business partner number or legacy id", "C-1001"),
                    ImportColumn.opt("role", "Role", "", "Technical"), ImportColumn.opt("primary", "Primary", "true or false", "false"));
        }
        @Override String kind() { return CrmW1.CONTACT_LINK; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "role");
            h.put("contact", cx.resolve("CRM_CONTACT", r.get("contact")).orElse(r.get("contact")));
            h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")));
            if (r.opt("primary") != null) h.put("primary", Boolean.parseBoolean(r.get("primary")));
            return h;
        }
    }

    @Component
    public static class Assets extends CrmImporters.Base {
        public Assets(DocEngine e, MasterDataDirectory md) { super(e, md); }
        @Override public String code() { return "CRM_ASSET"; }
        @Override public String title() { return "Installed assets"; }
        @Override public String description() { return "One row per system, licence or service a customer runs with us. Tickets can name an asset."; }
        @Override public String permission() { return CrmW1.P_IMPORT_ASSET; }
        @Override public int order() { return 1111; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "A-1"), ImportColumn.req("customer", "Customer", "Business partner number or legacy id", "C-1001"), ImportColumn.req("product", "Product or service", "", "SAP S/4HANA support"),
                    ImportColumn.opt("serialNo", "Serial or instance id", "", ""), ImportColumn.opt("installedOn", "Installed on", "YYYY-MM-DD", ""), ImportColumn.opt("warrantyUntil", "Support until", "YYYY-MM-DD", ""), ImportColumn.opt("site", "Site or environment", "", "PRD"));
        }
        @Override String kind() { return CrmW1.ASSET; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "product", "serialNo", "installedOn", "warrantyUntil", "site");
            h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")));
            return h;
        }
    }

    @Component
    public static class Articles extends CrmImporters.Base {
        public Articles(DocEngine e, MasterDataDirectory md) { super(e, md); }
        @Override public String code() { return "CRM_KB"; }
        @Override public String title() { return "Knowledge articles"; }
        @Override public String description() { return "One row per article, loaded as DRAFT; publish after review."; }
        @Override public String permission() { return CrmW1.P_IMPORT_KB; }
        @Override public int order() { return 1112; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "KB-1"), ImportColumn.req("title", "Title", "", "Reset a locked SAP user"), ImportColumn.req("body", "Solution", "", "Use SU01 ..."), ImportColumn.opt("category", "Category", "", ""),
                    ImportColumn.opt("tags", "Tags", "Comma separated", "sap,user"), ImportColumn.opt("product", "Product", "", ""));
        }
        @Override String kind() { return CrmW1.KB_ARTICLE; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) { Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "title", "body", "category", "tags", "product"); return h; }
    }
}
