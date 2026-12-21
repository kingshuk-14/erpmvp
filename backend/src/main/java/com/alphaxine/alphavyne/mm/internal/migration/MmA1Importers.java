package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMigrationPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Opening data for procurement (MM-099): purchasing price conditions, vendor purchasing data and open purchase orders. All of them go through the document engine, so field rules, number ranges, scope and audit apply. */
public final class MmA1Importers {
    private MmA1Importers() {}

    abstract static class Base implements ImportHandler {
        final DocEngine engine; final OrgDirectory org; final MasterDataDirectory md;
        Base(DocEngine engine, OrgDirectory org, MasterDataDirectory md) { this.engine = engine; this.org = org; this.md = md; }
        @Override public String module() { return "mm"; }
        String vendor(ImportContext cx, ImportRow r) { return cx.resolve("BUSINESS_PARTNER", r.get("vendor")).orElse(r.get("vendor")); }
        String material(ImportContext cx, ImportRow r) { return cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material")); }
        int minor(String company) { String c = org.companyCurrency(company).orElse(null); return c == null ? 2 : md.currencyMinorUnits(c).orElse(2); }
    }

    @Component
    public static class PriceConditionImporter extends Base {
        public PriceConditionImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "MM_PRICE_CONDITION"; }
        @Override public String title() { return "Purchasing price conditions"; }
        @Override public String description() { return "One row per vendor, material and validity: the agreed unit price (major units) that the order price check compares against. Vendor and material are numbers or legacy ids; the currency is the company currency."; }
        @Override public String permission() { return MmMigrationPermissions.PRICE_CONDITION_IMPORT; }
        @Override public int order() { return 60; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("vendor", "Vendor", "Business partner number or legacy id", "V-100"), ImportColumn.req("material", "Material", "Material number or legacy id", "MAT-0001"), ImportColumn.req("companyCode", "Company code", "", "1000"),
                    ImportColumn.opt("plant", "Plant", "Blank = every plant", ""), ImportColumn.req("unitPrice", "Unit price", "Major units", "50.00"), ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-04-01"), ImportColumn.req("validTo", "Valid to", "YYYY-MM-DD", "2027-03-31"));
        }
        @Override public List<String> keyColumns() { return List.of("vendor", "material", "plant", "validFrom"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, r)); h.put("material", material(cx, r)); h.put("companyCode", r.get("companyCode")); h.put("currency", org.companyCurrency(r.get("companyCode")).orElse(null)); h.put("source", "MANUAL");
            if (r.opt("plant") != null) h.put("plant", r.get("plant"));
            h.put("unitPrice", ImportParse.nonNegativeMoney(r.get("unitPrice"), minor(r.get("companyCode"))));
            h.put("validFrom", ImportParse.date(r.get("validFrom")).toString()); h.put("validTo", ImportParse.date(r.get("validTo")).toString());
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                try { engine.check("mm", MmAwardTypes.PRICECOND, header(cx, r), List.of(), cx.user()).forEach(r::error); if (r.ok() && r.get("validTo").compareTo(r.get("validFrom")) < 0) r.error("Valid to is before valid from."); }
                catch (IllegalArgumentException e) { r.error(e.getMessage()); }
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("mm", MmAwardTypes.PRICECOND, header(cx, r), List.of(), cx.user()).number()); }
    }

    @Component
    public static class VendorPurchasingImporter extends Base {
        public VendorPurchasingImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "MM_VENDOR_PURCHASING"; }
        @Override public String title() { return "Vendor purchasing data"; }
        @Override public String description() { return "One row per vendor and company code: agreed payment terms (text) and delivery lead time in days."; }
        @Override public String permission() { return MmMigrationPermissions.VENDOR_PURCHASING_IMPORT; }
        @Override public int order() { return 55; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("vendor", "Vendor", "Business partner number or legacy id", "V-100"), ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.opt("paymentTerms", "Payment terms", "Text", "30 days net"), ImportColumn.opt("leadTimeDays", "Lead time (days)", "", "14"));
        }
        @Override public List<String> keyColumns() { return List.of("vendor", "companyCode"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, r)); h.put("companyCode", r.get("companyCode"));
            if (r.opt("paymentTerms") != null) h.put("paymentTerms", r.get("paymentTerms"));
            if (r.opt("leadTimeDays") != null) h.put("leadTimeDays", ImportParse.whole(r.get("leadTimeDays"), 0, 3650));
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("mm", MmAwardTypes.VENDORPURCH, header(cx, r), List.of(), cx.user()).forEach(r::error); } catch (IllegalArgumentException e) { r.error(e.getMessage()); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("mm", MmAwardTypes.VENDORPURCH, header(cx, r), List.of(), cx.user()).number()); }
    }

    /** Open purchase orders become DRAFT orders that the buyer reviews and releases; received quantities and open GR/IR are not carried (post goods receipts or opening stock separately). */
    @Component
    public static class OpenPoImporter extends Base {
        public OpenPoImporter(DocEngine e, OrgDirectory o, MasterDataDirectory m) { super(e, o, m); }
        @Override public String code() { return "MM_OPEN_PO"; }
        @Override public String title() { return "Open purchase orders (as drafts)"; }
        @Override public String description() { return "One row per order line; rows with the same poKey form one order. The order header is given on the first row. Orders are created as DRAFT (nothing is released, received or invoiced); review and release them. Prices in major units of the company currency."; }
        @Override public String permission() { return MmMigrationPermissions.OPEN_PO_IMPORT; }
        @Override public int order() { return 70; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("poKey", "Order key", "Your legacy order number; rows with the same key form one order", "4500001"), ImportColumn.opt("vendor", "Vendor", "First row of the order: number or legacy id", "V-100"), ImportColumn.opt("companyCode", "Company code", "First row", "1000"),
                    ImportColumn.opt("plant", "Plant", "First row", "1010"), ImportColumn.opt("docDate", "Order date", "First row, YYYY-MM-DD", "2026-10-01"), ImportColumn.opt("paymentTerms", "Payment terms", "First row", ""),
                    ImportColumn.req("material", "Material", "Number or legacy id", "MAT-0001"), ImportColumn.req("qty", "Quantity", "Ordered quantity", "10"), ImportColumn.req("uom", "Unit", "", "KG"), ImportColumn.req("unitPrice", "Unit price", "Major units", "50.00"), ImportColumn.opt("deliveryDate", "Delivery date", "YYYY-MM-DD", ""));
        }
        @Override public List<String> keyColumns() { return List.of("poKey", "material", "qty"); }
        private Map<String, List<ImportRow>> groups(List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(r.get("poKey"), k -> new ArrayList<>()).add(r); return g; }
        private Map<String, Object> header(ImportContext cx, ImportRow f) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("vendor", vendor(cx, f)); h.put("companyCode", f.get("companyCode")); h.put("plant", f.get("plant")); h.put("docDate", ImportParse.date(f.get("docDate")).toString()); h.put("currency", org.companyCurrency(f.get("companyCode")).orElse(null));
            if (f.opt("paymentTerms") != null) h.put("paymentTerms", f.get("paymentTerms"));
            h.put("note", "Imported open order " + f.get("poKey"));
            return h;
        }
        private List<Map<String, Object>> lines(ImportContext cx, List<ImportRow> g) {
            int mu = minor(g.get(0).get("companyCode"));
            List<Map<String, Object>> out = new ArrayList<>();
            for (ImportRow r : g) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("material", material(cx, r)); l.put("qty", ImportParse.decimal(r.get("qty"))); l.put("uom", r.get("uom")); l.put("unitPrice", ImportParse.money(r.get("unitPrice"), mu));
                if (r.opt("deliveryDate") != null) l.put("deliveryDate", ImportParse.date(r.get("deliveryDate")).toString());
                out.add(l);
            }
            return out;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) {
                ImportRow f = g.get(0);
                for (String k : new String[] {"vendor", "companyCode", "plant", "docDate"}) if (f.opt(k) == null) f.error("The first row of order " + f.get("poKey") + " needs " + k + ".");
                if (!f.ok()) continue;
                try { for (String e : engine.check("mm", MmDocTypes.PO, header(cx, f), lines(cx, g), cx.user())) f.error(e); } catch (IllegalArgumentException e) { f.error(e.getMessage()); }
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) { Doc d = engine.create("mm", MmDocTypes.PO, header(cx, g.get(0)), lines(cx, g), cx.user()); for (ImportRow r : g) r.ref(d.number()); }
        }
    }
}
