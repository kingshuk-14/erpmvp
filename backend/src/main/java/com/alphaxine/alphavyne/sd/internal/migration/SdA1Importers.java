package com.alphaxine.alphavyne.sd.internal.migration;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Opening data for sales (SD-083): pricing conditions, customer credit profiles and VALUE contracts (loaded as drafts). Conditions and contracts go through the document engine; credit profiles are reference data written with the same shape and audit entry as the configuration screen. */
public final class SdA1Importers {
    private SdA1Importers() {}

    @Component
    public static class ConditionImporter implements ImportHandler {
        private final DocEngine engine; private final MasterDataDirectory md; private final OrgDirectory org;
        public ConditionImporter(DocEngine e, MasterDataDirectory md, OrgDirectory org) { this.engine = e; this.md = md; this.org = org; }
        @Override public String code() { return "SD_CONDITION"; }
        @Override public String module() { return "sd"; }
        @Override public String title() { return "Pricing conditions"; }
        @Override public String description() { return "One row per condition. PRICE and amount discounts are in major units of the currency; percentage conditions in percent (10 = 10%). Material and customer are numbers or legacy ids; blank = all. Valid conditions are created ACTIVE."; }
        @Override public String permission() { return SdA1Types.P_IMPORT_CONDITION; }
        @Override public int order() { return 80; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("conditionType", "Condition type", String.join(", ", SdDocTypes.CONDITION_TYPES), "PRICE"), ImportColumn.opt("material", "Material", "Blank = all", ""), ImportColumn.opt("customer", "Customer", "Blank = all", ""), ImportColumn.opt("minQty", "Scale from quantity", "", ""),
                    ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-04-01"), ImportColumn.opt("validTo", "Valid to", "Blank = open", ""), ImportColumn.req("value", "Value", "Major units, or percent for percentage conditions", "100.00"), ImportColumn.opt("currency", "Currency", "Price and amount conditions", "INR"), ImportColumn.opt("description", "Description", "", ""));
        }
        @Override public List<String> keyColumns() { return List.of("conditionType", "material", "customer", "minQty", "validFrom"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            String type = r.get("conditionType").toUpperCase(java.util.Locale.ROOT);
            h.put("conditionType", type);
            if (r.opt("material") != null) h.put("material", cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material")));
            if (r.opt("customer") != null) h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")));
            if (r.opt("minQty") != null) h.put("minQty", ImportParse.decimal(r.get("minQty")));
            h.put("validFrom", ImportParse.date(r.get("validFrom")).toString());
            if (r.opt("validTo") != null) h.put("validTo", ImportParse.date(r.get("validTo")).toString());
            boolean pct = type.contains("PCT");
            if (pct) h.put("value", Math.round(ImportParse.decimal(r.get("value")).doubleValue() * 100));
            else { if (r.opt("currency") == null) throw new IllegalArgumentException("A price or amount condition needs a currency."); h.put("currency", ImportParse.currency(r.get("currency"))); h.put("value", ImportParse.nonNegativeMoney(r.get("value"), md.currencyMinorUnits(r.get("currency")).orElse(2))); }
            if (r.opt("description") != null) h.put("description", r.get("description"));
            return h;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("sd", SdDocTypes.CONDITION, header(cx, r), List.of(), cx.user()).forEach(r::error); } catch (IllegalArgumentException e) { r.error(e.getMessage()); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("sd", SdDocTypes.CONDITION, header(cx, r), List.of(), cx.user()).number()); }
    }

    @Component
    public static class CreditProfileImporter implements ImportHandler {
        private final RecordStores stores; private final MasterDataDirectory md; private final AuditLog audit; private final Clock clock;
        public CreditProfileImporter(RecordStores stores, MasterDataDirectory md, AuditLog audit, Clock clock) { this.stores = stores; this.md = md; this.audit = audit; this.clock = clock; }
        @Override public String code() { return "SD_CREDIT_PROFILE"; }
        @Override public String module() { return "sd"; }
        @Override public String title() { return "Customer credit profiles"; }
        @Override public String description() { return "One row per customer: credit limit in major units of the company currency, mode WARN or BLOCK, and an optional hold flag. A customer that already has a profile is refused (change it on the configuration screen)."; }
        @Override public String permission() { return SdA1Types.P_IMPORT_CREDIT; }
        @Override public int order() { return 85; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("customer", "Customer", "Business partner number or legacy id", "C-100"), ImportColumn.req("limit", "Credit limit", "Major units", "500000.00"), ImportColumn.req("mode", "Mode", "WARN or BLOCK", "WARN"), ImportColumn.opt("hold", "On hold", "true or false", "false"), ImportColumn.opt("companyCode", "Company code", "For the currency of the limit; blank = two decimals", ""));
        }
        @Override public List<String> keyColumns() { return List.of("customer"); }
        private String customer(ImportContext cx, ImportRow r) { return cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer")); }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                String c = customer(cx, r);
                if (!md.businessPartnerHasRole(c, "CUSTOMER")) r.error("Business partner " + c + " does not exist or is not a customer.");
                if (!Arrays.asList(SdDocTypes.CREDIT_MODES).contains(r.get("mode").toUpperCase(java.util.Locale.ROOT))) r.error("Mode must be WARN or BLOCK.");
                if (r.opt("hold") != null && !List.of("true", "false").contains(r.get("hold").toLowerCase(java.util.Locale.ROOT))) r.error("On hold must be true or false.");
                try { ImportParse.nonNegativeMoney(r.get("limit"), 2); } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
                if (stores.of("sd").find("ref.CREDIT_PROFILE", c.toUpperCase(java.util.Locale.ROOT)).isPresent()) r.error("Customer " + c + " already has a credit profile.");
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                String c = customer(cx, r).toUpperCase(java.util.Locale.ROOT);
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("limit", ImportParse.nonNegativeMoney(r.get("limit"), 2)); data.put("mode", r.get("mode").toUpperCase(java.util.Locale.ROOT)); data.put("hold", r.opt("hold") != null && Boolean.parseBoolean(r.get("hold").toLowerCase(java.util.Locale.ROOT)));
                Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
                Doc d = stores.of("sd").insert(new Doc(0, "ref.CREDIT_PROFILE", c, null, "ACTIVE", null, null, null, 0, data, cx.user().username(), at, cx.user().username(), at, 0));
                audit.record(AuditEvent.of(cx.user().username(), "sd", "REFERENCE_CREATED", "ref.CREDIT_PROFILE", c).withAfter(Data.mapOf("limit", data.get("limit"), "mode", data.get("mode"), "hold", data.get("hold"))).withDetail("data migration"));
                r.ref(d.number());
            }
        }
    }

    @Component
    public static class ContractImporter implements ImportHandler {
        private final DocEngine engine; private final MasterDataDirectory md; private final OrgDirectory org;
        public ContractImporter(DocEngine e, MasterDataDirectory md, OrgDirectory org) { this.engine = e; this.md = md; this.org = org; }
        @Override public String code() { return "SD_CONTRACT"; }
        @Override public String module() { return "sd"; }
        @Override public String title() { return "Sales contracts (value contracts, as drafts)"; }
        @Override public String description() { return "One row per value contract: customer, validity, target value in major units of the company currency and the material it covers (a contract needs at least one line). Contracts are created as DRAFT; review and activate them. Quantity contracts with several materials are entered on screen."; }
        @Override public String permission() { return SdA1Types.P_IMPORT_CONTRACT; }
        @Override public int order() { return 90; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("legacyId", "Legacy id", "Identifies the row across re-runs", "SC-1"), ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.req("customer", "Customer", "Business partner number or legacy id", "C-100"), ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-04-01"),
                    ImportColumn.req("validTo", "Valid to", "YYYY-MM-DD", "2027-03-31"), ImportColumn.req("targetValue", "Target value", "Major units", "1000000.00"), ImportColumn.req("material", "Material", "Number or legacy id of the material the contract covers", "MAT-0001"), ImportColumn.req("uom", "Unit", "", "EA"), ImportColumn.opt("agreedPrice", "Agreed unit price", "Major units; blank = priced from conditions", ""), ImportColumn.opt("customerRef", "Customer's contract reference", "", ""), ImportColumn.opt("paymentTerms", "Payment terms", "", ""));
        }
        @Override public List<String> keyColumns() { return List.of("legacyId"); }
        Map<String, Object> header(ImportContext cx, ImportRow r) {
            Map<String, Object> h = new LinkedHashMap<>();
            String ccy = org.companyCurrency(r.get("companyCode")).orElse(null);
            h.put("companyCode", r.get("companyCode")); h.put("customer", cx.resolve("BUSINESS_PARTNER", r.get("customer")).orElse(r.get("customer"))); h.put("kind", "VALUE"); h.put("currency", ccy);
            h.put("validFrom", ImportParse.date(r.get("validFrom")).toString()); h.put("validTo", ImportParse.date(r.get("validTo")).toString());
            h.put("targetValue", ImportParse.nonNegativeMoney(r.get("targetValue"), ccy == null ? 2 : md.currencyMinorUnits(ccy).orElse(2)));
            for (String k : new String[] {"customerRef", "paymentTerms"}) if (r.opt(k) != null) h.put(k, r.get(k));
            return h;
        }
        List<Map<String, Object>> lines(ImportContext cx, ImportRow r) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("material", cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material"))); l.put("uom", r.get("uom"));
            if (r.opt("agreedPrice") != null) l.put("unitPrice", ImportParse.nonNegativeMoney(r.get("agreedPrice"), org.companyCurrency(r.get("companyCode")).flatMap(md::currencyMinorUnits).orElse(2)));
            return List.of(l);
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { try { engine.check("sd", SdExt.CONTRACT, header(cx, r), lines(cx, r), cx.user()).forEach(r::error); } catch (IllegalArgumentException e) { r.error(e.getMessage()); } }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) { for (ImportRow r : rows) r.ref(engine.create("sd", SdExt.CONTRACT, header(cx, r), lines(cx, r), cx.user()).number()); }
    }
}
