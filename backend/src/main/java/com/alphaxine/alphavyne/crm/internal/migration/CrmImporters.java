package com.alphaxine.alphavyne.crm.internal.migration;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Data migration of CRM (CRM-044): leads, contacts and opportunities from a legacy CRM or spreadsheets. Each row is created through the document engine (field rules, numbering, scope, audit); nothing is posted. */
public final class CrmImporters {
    private CrmImporters() {}

    public abstract static class Base implements ImportHandler {
        final DocEngine engine;
        final MasterDataDirectory md;

        protected Base(DocEngine engine, MasterDataDirectory md) { this.engine = engine; this.md = md; }

        @Override public String module() { return "crm"; }
        @Override public int order() { return 120; }
        abstract String kind();
        abstract Map<String, Object> header(ImportContext cx, ImportRow r);
        @Override public List<String> keyColumns() { return List.of("legacyId"); }

        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                if (!r.ok()) continue;
                try { for (String e : engine.check("crm", kind(), header(cx, r), List.of(), cx.user())) r.error(e); }
                catch (IllegalArgumentException e) { r.error(e.getMessage()); }
            }
        }

        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { Doc d = engine.create("crm", kind(), header(cx, r), List.of(), cx.user()); r.ref(d.number()); }
        }

        int minor(String ccy) { return md.currencyMinorUnits(ccy == null ? "" : ccy).orElse(2); }
        static void put(Map<String, Object> h, ImportRow r, String... cols) { for (String c : cols) if (r.opt(c) != null) h.put(c, r.get(c)); }
    }

    @Component
    public static class LeadImporter extends Base {
        public LeadImporter(DocEngine e, MasterDataDirectory md) { super(e, md); }
        @Override public String code() { return "CRM_LEAD"; }
        @Override public String title() { return "Leads"; }
        @Override public String description() { return "One row per lead. Leads are created NEW and scored by the configured rules; owner defaults to the importing user. Estimated value is in major units of the given currency (default two decimals)."; }
        @Override public String permission() { return CrmA1Types.P_IMPORT_LEAD; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "L-1001"), ImportColumn.req("name", "Contact name", "", "A. Sharma (demo)"), ImportColumn.opt("organisation", "Organisation", "", ""), ImportColumn.opt("email", "Email", "", ""),
                    ImportColumn.opt("phone", "Phone", "", ""), ImportColumn.opt("source", "Source", "REFERRAL, EVENT, WEB, CAMPAIGN, COLD or OTHER", "WEB"), ImportColumn.opt("estimatedValue", "Estimated value", "Major units", ""), ImportColumn.opt("currency", "Currency of the value", "", ""), ImportColumn.opt("owner", "Owner", "User name", ""));
        }
        @Override String kind() { return CrmDocTypes.LEAD; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "name", "organisation", "email", "phone", "source", "owner");
            if (r.opt("estimatedValue") != null) h.put("estimatedValue", ImportParse.nonNegativeMoney(r.get("estimatedValue"), minor(r.opt("currency"))));
            return h;
        }
    }

    @Component
    public static class ContactImporter extends Base {
        public ContactImporter(DocEngine e, MasterDataDirectory md) { super(e, md); }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            super.validate(cx, rows);
            for (ImportRow r : rows) if (r.opt("email") != null && !r.get("email").matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) r.error("The email address '" + r.get("email") + "' is not valid.");
        }
        @Override public String code() { return "CRM_CONTACT"; }
        @Override public String title() { return "Contacts"; }
        @Override public String description() { return "One row per contact of a customer. The customer is the business partner number or the legacy id from the BUSINESS_PARTNER import."; }
        @Override public String permission() { return CrmA1Types.P_IMPORT_CONTACT; }
        @Override public int order() { return 125; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "C-1001"), ImportColumn.req("name", "Name", "", "R. Das (demo)"), ImportColumn.opt("customer", "Customer", "Business partner number or legacy id", ""), ImportColumn.opt("role", "Role or title", "", ""),
                    ImportColumn.opt("email", "Email", "", ""), ImportColumn.opt("phone", "Phone", "", ""));
        }
        @Override String kind() { return CrmDocTypes.CONTACT; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "name", "role", "email", "phone");
            if (r.opt("customer") != null) h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")));
            return h;
        }
    }

    @Component
    public static class OpportunityImporter extends Base {
        private final com.alphaxine.alphavyne.platform.common.records.RecordStores stores;
        public OpportunityImporter(DocEngine e, MasterDataDirectory md, com.alphaxine.alphavyne.platform.common.records.RecordStores stores) { super(e, md); this.stores = stores; }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            super.validate(cx, rows);
            for (ImportRow r : rows) if (r.opt("stage") != null && stores.of("crm").find("ref." + CrmDocTypes.PIPELINE_STAGE, r.get("stage")).filter(x -> "ACTIVE".equals(x.status())).isEmpty()) r.error("Pipeline stage " + r.get("stage") + " is not an active stage.");
        }
        @Override public String code() { return "CRM_OPPORTUNITY"; }
        @Override public String title() { return "Opportunities"; }
        @Override public String description() { return "One row per open opportunity without product lines (value is the estimate). The stage must be an active pipeline stage; the customer is a business partner number or legacy id."; }
        @Override public String permission() { return CrmA1Types.P_IMPORT_OPP; }
        @Override public int order() { return 130; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "O-1001"), ImportColumn.req("name", "Opportunity", "", "Support renewal (demo)"), ImportColumn.opt("customer", "Customer", "Business partner number or legacy id", ""), ImportColumn.req("stage", "Pipeline stage", "Code of an active stage", "PROSPECTING"),
                    ImportColumn.req("currency", "Currency", "", "INR"), ImportColumn.opt("estimatedValue", "Estimated value", "Major units", "100000.00"), ImportColumn.opt("expectedClose", "Expected close", "YYYY-MM-DD", ""), ImportColumn.opt("owner", "Owner", "User name", ""));
        }
        @Override String kind() { return CrmDocTypes.OPPORTUNITY; }
        @Override Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>(); put(h, r, "name", "stage", "currency", "owner");
            if (r.opt("customer") != null) h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")));
            if (r.opt("estimatedValue") != null) h.put("estimatedValue", ImportParse.nonNegativeMoney(r.get("estimatedValue"), minor(r.get("currency"))));
            if (r.opt("expectedClose") != null) h.put("expectedClose", ImportParse.date(r.get("expectedClose")).toString());
            return h;
        }
    }
}
