package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Data migration of Controlling documents (CO-077): internal orders and opening actuals. Both create through the document engine, so every field rule, number range, scope check, period lock and
 * audit entry applies; neither posts to the ledger. Money in major units of the currency (the company currency when the column is blank).
 */
public final class CoOpeningImporters {
    private CoOpeningImporters() {}

    static int minor(OrgDirectory org, MasterDataDirectory md, String company, String currency) {
        String cur = currency != null ? currency : org.companyCurrency(company).orElseThrow(() -> new IllegalArgumentException("Company code " + company + " does not exist."));
        return md.currencyMinorUnits(cur).orElseThrow(() -> new IllegalArgumentException("Currency " + cur + " is not in master data."));
    }

    /** One row per internal order, loaded PLANNED (nothing is released and nothing is collected); the legacy key is remembered so later loads can name the order as a parent. */
    @Component
    public static class InternalOrderImporter implements ImportHandler {
        private final DocEngine engine;
        private final OrgDirectory org;
        private final MasterDataDirectory md;

        public InternalOrderImporter(DocEngine engine, OrgDirectory org, MasterDataDirectory md) { this.engine = engine; this.org = org; this.md = md; }

        @Override public String code() { return "CO_INTERNAL_ORDER"; }
        @Override public String module() { return "co"; }
        @Override public String title() { return "Internal orders"; }
        @Override public String description() { return "One row per internal order, created PLANNED (release it in Controlling). The company code, responsible cost centre and (when you use order types) the order type must exist. A parent order is an order number or the legacy key of an order loaded earlier. Budget in major units. Nothing is posted."; }
        @Override public int order() { return 930; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("orderKey", "Order key", "Your legacy order id; remembered so a parent can name it", "LEG-IO-001"), ImportColumn.req("name", "Name", "", "Rollout campaign (demo)"), ImportColumn.req("orderType", "Order type", "CAPEX, RD or CAMPAIGN", "CAMPAIGN"),
                    ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.req("costCentre", "Responsible cost centre", "", "CC-ADM"), ImportColumn.req("budget", "Budget", "Major units", "50000.00"), ImportColumn.opt("currency", "Currency", "Blank = the company currency", ""),
                    ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-04-01"), ImportColumn.opt("validTo", "Valid to", "YYYY-MM-DD", ""), ImportColumn.opt("receiverCostCentre", "Settlement receiver cost centre", "R&D and campaigns", ""),
                    ImportColumn.opt("orderTypeCode", "Order type code", "From the order type master", ""), ImportColumn.opt("parent", "Parent order", "Order number or legacy key", ""));
        }
        @Override public List<String> keyColumns() { return List.of("orderKey"); }
        @Override public String permission() { return CoW1.P_IMPORT_ORDER; }

        private Map<String, Object> header(ImportContext cx, ImportRow r) {
            String company = r.get("companyCode");
            int minor = minor(org, md, company, r.opt("currency"));
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("name", r.get("name")); h.put("orderType", r.get("orderType").toUpperCase(java.util.Locale.ROOT)); h.put("companyCode", company); h.put("costCentre", r.get("costCentre"));
            h.put("budget", ImportParse.nonNegativeMoney(r.get("budget"), minor)); h.put("currency", r.opt("currency") != null ? r.get("currency") : org.companyCurrency(company).orElseThrow());
            h.put("validFrom", ImportParse.date(r.get("validFrom")).toString());
            if (r.opt("validTo") != null) h.put("validTo", ImportParse.date(r.get("validTo")).toString());
            if (r.opt("receiverCostCentre") != null) h.put("receiverCostCentre", r.get("receiverCostCentre"));
            if (r.opt("orderTypeCode") != null) h.put("orderTypeCode", r.get("orderTypeCode"));
            if (r.opt("parent") != null) h.put("parentOrder", cx.resolve("CO_INTERNAL_ORDER", r.get("parent")).orElse(r.get("parent")));
            return h;
        }

        @Override
        public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                try { engine.check("co", CoDocTypes.INTORDER, header(cx, r), List.of(), cx.user()).forEach(r::error); }
                catch (IllegalArgumentException e) { r.error(e.getMessage()); }
            }
        }

        @Override
        public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { Doc d = engine.create("co", CoDocTypes.INTORDER, header(cx, r), List.of(), cx.user()); r.ref(d.number()); }
        }
    }

    /** One row per opening actual (cost carried over from the old system): a cost-centre actual on the stated date, optionally on an order. Posted through the normal path, so the cost element, cost-centre master and period rules apply. */
    @Component
    public static class OpeningActualImporter implements ImportHandler {
        private final DocEngine engine;
        private final OrgDirectory org;
        private final MasterDataDirectory md;
        private final com.alphaxine.alphavyne.co.internal.service.CoControlService controls;

        public OpeningActualImporter(DocEngine engine, OrgDirectory org, MasterDataDirectory md, com.alphaxine.alphavyne.co.internal.service.CoControlService controls) { this.engine = engine; this.org = org; this.md = md; this.controls = controls; }

        @Override public String code() { return "CO_OPENING_ACTUAL"; }
        @Override public String module() { return "co"; }
        @Override public String title() { return "Opening cost-centre actuals"; }
        @Override public String description() { return "One row per cost-centre actual carried over from the old system (cost centre, cost element, date, amount in major units, optional internal order). Created through the normal posting path, so the cost element master, the cost-centre master and the period rules apply. No ledger entry is created: load the ledger opening balances separately and run the FI-CO reconciliation."; }
        @Override public int order() { return 940; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("ref", "Reference", "Your legacy line id (unique)", "OA-001"), ImportColumn.req("companyCode", "Company code", "", "1000"), ImportColumn.req("costCentre", "Cost centre", "", "CC-ADM"), ImportColumn.req("costElement", "Cost element", "", "520100"),
                    ImportColumn.req("postingDate", "Posting date", "YYYY-MM-DD", "2026-03-31"), ImportColumn.req("amount", "Amount", "Major units, positive", "12000.00"), ImportColumn.opt("currency", "Currency", "Blank = the company currency", ""),
                    ImportColumn.opt("internalOrder", "Internal order", "Order number or legacy key from the CO_INTERNAL_ORDER import", ""), ImportColumn.opt("description", "Description", "", "Opening actual (migration)"));
        }
        @Override public List<String> keyColumns() { return List.of("ref"); }
        @Override public String permission() { return CoW1.P_IMPORT_ACTUAL; }

        private Map<String, Object> header(ImportContext cx, ImportRow r) {
            String company = r.get("companyCode");
            int minor = minor(org, md, company, r.opt("currency"));
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("costCentre", r.get("costCentre")); h.put("companyCode", company); h.put("postingDate", ImportParse.date(r.get("postingDate")).toString()); h.put("costElement", r.get("costElement"));
            long amount = ImportParse.nonNegativeMoney(r.get("amount"), minor);
            if (amount <= 0) throw new IllegalArgumentException("The amount must be above zero.");
            h.put("amount", amount); h.put("currency", r.opt("currency") != null ? r.get("currency") : org.companyCurrency(company).orElseThrow());
            h.put("description", r.opt("description") != null ? r.get("description") : "Opening actual (migration) " + r.get("ref"));
            if (r.opt("internalOrder") != null) h.put("internalOrder", cx.resolve("CO_INTERNAL_ORDER", r.get("internalOrder")).orElse(r.get("internalOrder")));
            return h;
        }

        @Override
        public void validate(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                try {
                    Map<String, Object> h = header(cx, r);
                    engine.check("co", CoDocTypes.ACTUAL, h, List.of(), cx.user()).forEach(r::error);
                    // the business rules run at commit; a period or master data refusal is reported here so the batch does not abort half way
                    java.time.LocalDate date = java.time.LocalDate.parse((String) h.get("postingDate"));
                    controls.guardPeriod((String) h.get("companyCode"), date, "ACTUAL");
                    controls.guardDirect((String) h.get("costCentre"), date, (String) h.get("costElement"));
                } catch (IllegalArgumentException | com.alphaxine.alphavyne.platform.common.PlatformException e) { r.error(e.getMessage()); }
            }
        }

        @Override
        public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) { Doc d = engine.create("co", CoDocTypes.ACTUAL, header(cx, r), List.of(), cx.user()); r.ref(d.number()); }
        }
    }
}
