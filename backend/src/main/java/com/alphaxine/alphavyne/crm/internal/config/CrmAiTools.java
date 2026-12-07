package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools of CRM: read-only, run as the asking user. */
public final class CrmAiTools {
    private CrmAiTools() {}

    @Component
    public static class SearchLeads implements AiTool {
        private final DocEngine engine;
        public SearchLeads(DocEngine engine) { this.engine = engine; }
        @Override public String name() { return "crm.search_leads"; }
        @Override public String description() { return "List leads with their rule-based score, band (HOT, WARM, COLD) and the reasons for the points, highest score first. Optional status filter."; }
        @Override public String requiredPermission() { return "crm.lead.read"; }
        @Override public List<Param> parameters() { return List.of(new Param("status", "string", "NEW, QUALIFIED, CONVERTED or DISQUALIFIED", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            RecordStore.Query q = RecordStore.Query.of(CrmDocTypes.LEAD).limit(200);
            if (args.get("status") instanceof String s && !s.isBlank()) q = q.status(s.trim().toUpperCase());
            List<Object> rows = new ArrayList<>();
            engine.list("crm", CrmDocTypes.LEAD, q, caller).stream().sorted(Comparator.comparingLong((Doc d) -> Data.lng(d.data(), "score")).reversed()).limit(15)
                    .forEach(d -> rows.add(Data.mapOf("number", d.number(), "name", Data.str(d.data(), "name"), "organisation", Data.str(d.data(), "organisation") == null ? "" : Data.str(d.data(), "organisation"), "status", d.status(), "score", Data.lng(d.data(), "score"),
                            "band", Data.str(d.data(), "scoreBand"), "reasons", d.data().get("scoreReasons"))));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("note", "Scores come from the configured points table (Admin Console, Configuration items crm.scoring.*), not a trained model."); out.put("rows", rows);
            return out;
        }
    }

    @Component
    public static class PipelineForecast implements AiTool {
        private final CrmFlows flows;
        public PipelineForecast(CrmFlows flows) { this.flows = flows; }
        @Override public String name() { return "crm.pipeline_forecast"; }
        @Override public String description() { return "The open sales pipeline by stage and expected close month, unweighted and weighted by stage probability, plus the value won so far."; }
        @Override public String requiredPermission() { return CrmPermissions.FORECAST_READ; }
        @Override public List<Param> parameters() { return List.of(); }
        @Override public Object execute(Map<String, Object> args, Principal caller) { return flows.forecast(caller); }
    }

    @Component
    public static class Customer360 implements AiTool {
        private final CrmFlows flows;
        public Customer360(CrmFlows flows) { this.flows = flows; }
        @Override public String name() { return "crm.customer_360"; }
        @Override public String description() { return "Everything about one customer account the user may see: contacts, opportunities, service tickets, activities, sales documents and the receivable balance."; }
        @Override public String requiredPermission() { return CrmPermissions.CUSTOMER360_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("customer", "string", "Customer business partner number", true), new Param("companyCode", "string", "Company code, for the receivable balance", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("customer") instanceof String c) || c.isBlank()) return Map.of("error", "Give the customer number.");
            return flows.customer360(c.trim(), args.get("companyCode") instanceof String cc ? cc.trim() : null, caller);
        }
    }

    @Component
    public static class QuotaAttainment implements AiTool {
        private final com.alphaxine.alphavyne.crm.internal.service.ForecastService forecasts;
        public QuotaAttainment(com.alphaxine.alphavyne.crm.internal.service.ForecastService forecasts) { this.forecasts = forecasts; }
        @Override public String name() { return "crm.quota_attainment"; }
        @Override public String description() { return "Sales quota attainment per owner and month: quota, won, commit, best case and pipeline value, attainment and projection against the quota."; }
        @Override public String requiredPermission() { return CrmPermissions.FORECAST_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("from", "string", "First month, YYYY-MM", true), new Param("to", "string", "Last month, YYYY-MM", true)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            return forecasts.attainment(args.get("from") instanceof String f ? f : null, args.get("to") instanceof String t ? t : null, caller);
        }
    }

    @Component
    public static class ChurnRisk implements AiTool {
        private final com.alphaxine.alphavyne.crm.internal.service.CrmAccountService accounts;
        public ChurnRisk(com.alphaxine.alphavyne.crm.internal.service.CrmAccountService accounts) { this.accounts = accounts; }
        @Override public String name() { return "crm.churn_risk"; }
        @Override public String description() { return "Churn and renewal risk of one customer account from a configured points table (quiet account, overdue invoices, open high-priority tickets, lost deals, no recent orders, recurring plan ending or suspended), with the reason for every point. Not a trained model."; }
        @Override public String requiredPermission() { return CrmPermissions.CHURN_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("customer", "string", "Customer business partner number", true), new Param("companyCode", "string", "Company code, for overdue invoices", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("customer") instanceof String c) || c.isBlank()) return Map.of("error", "Give the customer number.");
            return accounts.churnRisk(c.trim(), args.get("companyCode") instanceof String cc ? cc.trim() : null, caller);
        }
    }

    @Component
    public static class AccountGroup implements AiTool {
        private final com.alphaxine.alphavyne.crm.internal.service.CrmAccountService accounts;
        public AccountGroup(com.alphaxine.alphavyne.crm.internal.service.CrmAccountService accounts) { this.accounts = accounts; }
        @Override public String name() { return "crm.account_group"; }
        @Override public String description() { return "The account hierarchy of a customer (parents and subsidiaries) with open pipeline, open tickets and receivable balance per account and in total."; }
        @Override public String requiredPermission() { return CrmPermissions.CUSTOMER360_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("customer", "string", "Customer business partner number", true), new Param("companyCode", "string", "Company code, for receivables", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("customer") instanceof String c) || c.isBlank()) return Map.of("error", "Give the customer number.");
            return accounts.group(c.trim(), args.get("companyCode") instanceof String cc ? cc.trim() : null, caller);
        }
    }
}
