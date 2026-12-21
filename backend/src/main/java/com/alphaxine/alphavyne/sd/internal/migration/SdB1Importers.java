package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.sd.api.SdB1;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Open quotations and open sales orders from the old system (the A1 notes' open item). A row is one document with one line; every document is created as a DRAFT through the document engine, so the usual
 * checks apply (customer, plant, prices) and a person confirms it, which runs the credit and availability checks on the day. Nothing is posted by the load.
 */
public final class SdB1Importers {
    private SdB1Importers() {}

    abstract static class Base implements ImportHandler {
        final DocEngine engine; final MasterDataDirectory md; final OrgDirectory org;
        Base(DocEngine e, MasterDataDirectory md, OrgDirectory org) { this.engine = e; this.md = md; this.org = org; }
        abstract String kind();
        abstract void extraHeader(ImportRow r, Map<String, Object> h);
        @Override public String module() { return "sd"; }
        @Override public List<String> keyColumns() { return List.of("legacyId"); }
        List<ImportColumn> common() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "OLD-1001"), ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.req("customer", "Customer", "Business partner number or legacy id", "C-100"),
                    ImportColumn.req("plant", "Plant", "", "1000"), ImportColumn.req("docDate", "Document date", "YYYY-MM-DD", "2026-11-01"), ImportColumn.req("material", "Material", "Number or legacy id", "M-100"), ImportColumn.req("qty", "Quantity", "Up to 3 decimals", "10"),
                    ImportColumn.req("uom", "Unit", "", "EA"), ImportColumn.opt("unitPrice", "Unit price", "Major units of the company currency; blank = priced from the conditions", "1500.00"), ImportColumn.opt("customerPO", "Customer's purchase order", "", "PO-77"));
        }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            String ccy = org.companyCurrency(r.get("companyCode")).orElse(null);
            h.put("companyCode", r.get("companyCode")); h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer"))); h.put("plant", r.get("plant")); h.put("currency", ccy);
            h.put("docDate", ImportParse.date(r.get("docDate")).toString());
            if (r.opt("customerPO") != null) h.put("customerPO", r.get("customerPO"));
            extraHeader(r, h);
            return h;
        }
        List<Map<String, Object>> lines(ImportContext cx, ImportRow r) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("material", cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material"))); l.put("uom", r.get("uom"));
            l.put("qty", new BigDecimal(ImportParse.qtyMilli(r.get("qty"))).movePointLeft(3));
            if (r.opt("unitPrice") != null) l.put("unitPrice", ImportParse.nonNegativeMoney(r.get("unitPrice"), org.companyCurrency(r.get("companyCode")).flatMap(md::currencyMinorUnits).orElse(2)));
            return List.of(l);
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("sd", kind(), header(cx, r), lines(cx, r), cx.user()).forEach(r::error); } catch (IllegalArgumentException e) { r.error(e.getMessage()); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("sd", kind(), header(cx, r), lines(cx, r), cx.user()).number()); }
    }

    @Component
    public static class OrderImporter extends Base {
        public OrderImporter(DocEngine e, MasterDataDirectory md, OrgDirectory org) { super(e, md, org); }
        @Override String kind() { return SdDocTypes.ORDER; }
        @Override public String code() { return "SD_ORDER"; }
        @Override public String title() { return "Open sales orders (as drafts)"; }
        @Override public String description() { return "One row per open sales order with one line: customer, plant, shipping storage location, date, material, quantity still to deliver and price. Loaded as a draft; confirming it runs the credit and availability checks. Nothing is posted."; }
        @Override public String permission() { return SdB1.P_IMPORT_ORDER; }
        @Override public int order() { return 95; }
        @Override public List<ImportColumn> columns() {
            List<ImportColumn> c = new java.util.ArrayList<>(common());
            c.add(ImportColumn.req("storageLocation", "Shipping storage location", "", "0001")); c.add(ImportColumn.opt("requestedDate", "Requested delivery date", "YYYY-MM-DD", "2026-12-15"));
            return c;
        }
        @Override void extraHeader(ImportRow r, Map<String, Object> h) {
            h.put("storageLocation", r.get("storageLocation"));
            if (r.opt("requestedDate") != null) h.put("requestedDate", ImportParse.date(r.get("requestedDate")).toString());
        }
    }

    @Component
    public static class QuotationImporter extends Base {
        public QuotationImporter(DocEngine e, MasterDataDirectory md, OrgDirectory org) { super(e, md, org); }
        @Override String kind() { return SdDocTypes.QUOTATION; }
        @Override public String code() { return "SD_QUOTATION"; }
        @Override public String title() { return "Open quotations (as drafts)"; }
        @Override public String description() { return "One row per open quotation with one line: customer, plant, date, validity, material, quantity and price. Loaded as a draft; a person marks it as sent. Nothing is posted."; }
        @Override public String permission() { return SdB1.P_IMPORT_QUOTATION; }
        @Override public int order() { return 94; }
        @Override public List<ImportColumn> columns() {
            List<ImportColumn> c = new java.util.ArrayList<>(common());
            c.add(ImportColumn.opt("validUntil", "Valid until", "YYYY-MM-DD", "2026-12-31"));
            return c;
        }
        @Override void extraHeader(ImportRow r, Map<String, Object> h) { if (r.opt("validUntil") != null) h.put("validUntil", ImportParse.date(r.get("validUntil")).toString()); }
    }
}
