package com.alphaxine.alphavyne.src.internal.migration;

import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcB2Permissions;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Opening data of Sourcing (SRC-058): supplier profiles, supplier documents and contracts (as drafts), and the wave B2 reference kinds. All go through the document engine, so field rules, number ranges and audit apply. */
public final class SrcB2Importers {
    private SrcB2Importers() {}

    abstract static class Base implements ImportHandler {
        final DocEngine engine; final OrgDirectory org; final MasterDataDirectory md;
        Base(DocEngine engine, OrgDirectory org, MasterDataDirectory md) { this.engine = engine; this.org = org; this.md = md; }
        @Override public String module() { return "src"; }
        String vendor(ImportContext cx, ImportRow r) { return cx.resolve("BUSINESS_PARTNER", r.get("vendor")).orElse(r.get("vendor")); }
        void put(Map<String, Object> h, ImportRow r, String... keys) { for (String k : keys) if (r.opt(k) != null) h.put(k, r.get(k)); }
        void check(String kind, Map<String, Object> h, List<Map<String, Object>> lines, ImportContext cx, ImportRow r) {
            try { engine.check("src", kind, h, lines, cx.user()).forEach(r::error); } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Component
    public static class SupplierProfileImporter extends Base {
        public SupplierProfileImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "SRC_SUPPROFILE"; }
        @Override public String title() { return "Supplier profiles"; }
        @Override public String description() { return "One row per existing vendor: country, category, qualification date and the ESG and diversity facts. Profiles are created as PENDING; qualify them after the load."; }
        @Override public String permission() { return SrcB2Permissions.MIGRATE_PROFILE; }
        @Override public int order() { return 90; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("vendor", "Vendor", "Business partner number or legacy id", "V-100"), ImportColumn.opt("country", "Country", "ISO-2", "IN"), ImportColumn.opt("category", "Category", "Sourcing category code", "SERV"),
                    ImportColumn.opt("qualifiedUntil", "Qualified until", "YYYY-MM-DD", ""), ImportColumn.opt("esgScore", "ESG score", "0-100", ""), ImportColumn.opt("financialScore", "Financial score", "0-100", ""),
                    ImportColumn.opt("smallEnterprise", "Small enterprise", "true or false", ""), ImportColumn.opt("localSupplier", "Local supplier", "true or false", ""));
        }
        @Override public List<String> keyColumns() { return List.of("vendor"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, r));
            put(h, r, "country", "category");
            if (r.opt("qualifiedUntil") != null) h.put("qualifiedUntil", ImportParse.date(r.get("qualifiedUntil")).toString());
            for (String k : new String[] {"esgScore", "financialScore"}) if (r.opt(k) != null) h.put(k, Long.parseLong(r.get(k).trim()));
            for (String k : new String[] {"smallEnterprise", "localSupplier"}) if (r.opt(k) != null) h.put(k, Boolean.parseBoolean(r.get(k).trim()));
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) { try { check(SrcDocTypes.SUPPROFILE, header(cx, r), List.of(), cx, r); } catch (RuntimeException e) { r.error(e.getMessage()); } } }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("src", SrcDocTypes.SUPPROFILE, header(cx, r), List.of(), cx.user()).number()); }
    }

    @Component
    public static class SupplierDocumentImporter extends Base {
        public SupplierDocumentImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "SRC_SUPDOC"; }
        @Override public String title() { return "Supplier documents (certificates, insurance, bank proof)"; }
        @Override public String description() { return "One row per document of an existing vendor: the document type, where the file is kept, issue and expiry dates. Documents are created as RECEIVED; a second person verifies them."; }
        @Override public String permission() { return SrcB2Permissions.MIGRATE_DOC; }
        @Override public int order() { return 91; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("vendor", "Vendor", "Business partner number or legacy id", "V-100"), ImportColumn.req("docType", "Document type", "Code of a supplier document type", "GST"), ImportColumn.req("reference", "File reference", "Where the file is kept", "DMS-1234"),
                    ImportColumn.opt("issuedOn", "Issued on", "YYYY-MM-DD", ""), ImportColumn.opt("validTo", "Valid until", "YYYY-MM-DD", ""));
        }
        @Override public List<String> keyColumns() { return List.of("vendor", "docType", "reference"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, r)); put(h, r, "docType", "reference");
            for (String k : new String[] {"issuedOn", "validTo"}) if (r.opt(k) != null) h.put(k, ImportParse.date(r.get(k)).toString());
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) { try { check(SrcDocTypes.SUPDOC, header(cx, r), List.of(), cx, r); } catch (RuntimeException e) { r.error(e.getMessage()); } } }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("src", SrcDocTypes.SUPDOC, header(cx, r), List.of(), cx.user()).number()); }
    }

    @Component
    public static class ContractImporter extends Base {
        public ContractImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "SRC_CONTRACT"; }
        @Override public String title() { return "Contracts and price agreements (as drafts)"; }
        @Override public String description() { return "One row per contract line; rows with the same contractKey form one contract (header on the first row). Contracts are created as DRAFT; a person activates them. Service and rate-card lines name a description instead of a material."; }
        @Override public String permission() { return SrcB2Permissions.MIGRATE_CONTRACT; }
        @Override public int order() { return 92; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("contractKey", "Contract key", "Your legacy contract number", "RC-2024-01"), ImportColumn.opt("vendor", "Vendor", "First row: business partner number or legacy id", "V-100"), ImportColumn.opt("companyCode", "Company code", "First row", "1000"),
                    ImportColumn.opt("validFrom", "Valid from", "First row, YYYY-MM-DD", "2026-04-01"), ImportColumn.opt("validTo", "Valid until", "First row, YYYY-MM-DD", "2027-03-31"), ImportColumn.opt("agreementType", "Agreement type", "First row: FRAMEWORK, CALL_OFF, SOW, RATE_CARD or VALUE", "RATE_CARD"),
                    ImportColumn.opt("valueCap", "Value cap", "First row, major units", ""), ImportColumn.opt("material", "Material", "Number or legacy id (blank for a service line)", ""), ImportColumn.opt("description", "Description", "Service, role or grade", "Senior consultant"),
                    ImportColumn.req("uom", "Unit", "", "HR"), ImportColumn.req("price", "Unit price", "Major units", "85.00"));
        }
        @Override public List<String> keyColumns() { return List.of("contractKey", "material", "description"); }
        private Map<String, List<ImportRow>> groups(List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(r.get("contractKey"), k -> new ArrayList<>()).add(r); return g; }
        private int minor(String company) { String c = org.companyCurrency(company).orElse(null); return c == null ? 2 : md.currencyMinorUnits(c).orElse(2); }
        private Map<String, Object> header(ImportContext cx, ImportRow f) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, f)); h.put("companyCode", f.get("companyCode")); h.put("currency", org.companyCurrency(f.get("companyCode")).orElse(null));
            h.put("docDate", ImportParse.date(f.get("validFrom")).toString()); h.put("validFrom", ImportParse.date(f.get("validFrom")).toString()); h.put("validTo", ImportParse.date(f.get("validTo")).toString());
            h.put("note", "Imported contract " + f.get("contractKey"));
            put(h, f, "agreementType");
            if (f.opt("valueCap") != null) h.put("valueCap", ImportParse.money(f.get("valueCap"), minor(f.get("companyCode"))));
            return h;
        }
        private List<Map<String, Object>> lines(ImportContext cx, List<ImportRow> g) {
            int mu = minor(g.get(0).get("companyCode"));
            List<Map<String, Object>> out = new ArrayList<>();
            for (ImportRow r : g) {
                Map<String, Object> l = new LinkedHashMap<>();
                if (r.opt("material") != null) l.put("material", cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material")));
                put(l, r, "description");
                l.put("uom", r.get("uom")); l.put("price", ImportParse.money(r.get("price"), mu));
                out.add(l);
            }
            return out;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) {
                ImportRow f = g.get(0);
                for (String k : new String[] {"vendor", "companyCode", "validFrom", "validTo"}) if (f.opt(k) == null) f.error("The first row of contract " + f.get("contractKey") + " needs " + k + ".");
                for (ImportRow r : g) if (r.opt("material") == null && r.opt("description") == null) r.error("A line needs a material or a description.");
                if (!f.ok()) continue;
                try { for (String e : engine.check("src", SrcDocTypes.CONTRACT, header(cx, f), lines(cx, g), cx.user())) f.error(e); } catch (IllegalArgumentException e) { f.error(e.getMessage()); }
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) { var d = engine.create("src", SrcDocTypes.CONTRACT, header(cx, g.get(0)), lines(cx, g), cx.user()); for (ImportRow r : g) r.ref(d.number()); }
        }
    }

    @Component
    public static class RegRequirementImporter extends RefKindImporter {
        public RegRequirementImporter(ReferenceApi refs) { super(refs, kindOf(new SrcDocTypes(), SrcB2.R_REG_REQ), "SRC_REG_REQUIREMENT", "Supplier registration requirements", 93); }
    }

    @Component
    public static class ServiceCatalogueImporter extends RefKindImporter {
        public ServiceCatalogueImporter(ReferenceApi refs) { super(refs, kindOf(new SrcDocTypes(), SrcB2.R_SVC), "SRC_SVC_CATALOG", "Services catalogue", 94); }
    }
}
