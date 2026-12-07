package com.alphaxine.alphavyne.src.internal.config;

import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Read-only copilot tools of sourcing (SRC-014/015, SRC-010): each runs the same service as the screen, under the caller's permission, and returns the figures the service computed. */
public final class SrcAiTools {
    private SrcAiTools() {}

    private static String str(Map<String, Object> a, String k) { return a.get(k) instanceof String s && !s.isBlank() ? s.trim() : null; }

    @Component
    public static class Supplier360Tool implements AiTool {
        private final SrcKit kit;
        public Supplier360Tool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.supplier_360"; }
        @Override public String description() { return "One supplier at a glance: qualification, scorecard, risk, spend, open contracts and orders, quality notifications and alerts."; }
        @Override public String requiredPermission() { return SrcPermissions.SUPPLIER360_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("vendor", "string", "Vendor business partner number", true)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            String v = str(args, "vendor");
            if (v == null) throw new PlatformException.Invalid("Give the vendor number.");
            return kit.insight().supplier360(v);
        }
    }

    @Component
    public static class ShortlistTool implements AiTool {
        private final SrcKit kit;
        public ShortlistTool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.shortlist_suppliers"; }
        @Override public String description() { return "Suggests suppliers to invite for a material or category, ranked from qualification, scorecard, risk and track record, with the reason for each."; }
        @Override public String requiredPermission() { return SrcPermissions.SHORTLIST_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", false), new Param("category", "string", "Sourcing category code", false), new Param("limit", "number", "How many (default 5)", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            int n = args.get("limit") instanceof Number x ? Math.max(1, Math.min(20, x.intValue())) : 5;
            if (str(args, "material") == null && str(args, "category") == null) throw new PlatformException.Invalid("Give a material or a category.");
            return Map.of("suppliers", kit.insight().shortlist(str(args, "material"), str(args, "category"), n));
        }
    }

    @Component
    public static class BenchmarkTool implements AiTool {
        private final SrcKit kit;
        public BenchmarkTool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.benchmark_price"; }
        @Override public String description() { return "Compares a unit price with what the company paid and was quoted before for the material (min, median, max, latest)."; }
        @Override public String requiredPermission() { return SrcPermissions.ANALYTICS_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", true), new Param("offered", "number", "Offered unit price in minor units (optional)", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            String m = str(args, "material");
            if (m == null) throw new PlatformException.Invalid("Give the material.");
            return kit.insight().benchmark(m, args.get("offered") instanceof Number x ? x.longValue() : null);
        }
    }

    @Component
    public static class SpendSummaryTool implements AiTool {
        private final SrcKit kit;
        public SpendSummaryTool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.spend_summary"; }
        @Override public String description() { return "Purchasing spend by category, vendor and month for a period (default: the last 12 months), with maverick-spend and contract-compliance figures."; }
        @Override public String requiredPermission() { return SrcPermissions.ANALYTICS_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("from", "string", "From date 2026-01-31 style (optional)", false), new Param("to", "string", "To date (optional)", false), new Param("company", "string", "Company code (optional)", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            LocalDate to = str(args, "to") == null ? kit.core().today() : LocalDate.parse(str(args, "to"));
            LocalDate from = str(args, "from") == null ? to.minusMonths(12) : LocalDate.parse(str(args, "from"));
            String company = str(args, "company");
            if (company != null && !caller.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company " + company + ".");
            return Map.of("spend", kit.insight().spend(from, to, company), "compliance", kit.insight().compliance(from, to, company));
        }
    }

    @Component
    public static class ContractExpiriesTool implements AiTool {
        private final SrcKit kit;
        public ContractExpiriesTool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.contract_expiries"; }
        @Override public String description() { return "Active contracts that end within the given number of days (default 90), with the vendor, end date and whether they renew automatically."; }
        @Override public String requiredPermission() { return SrcPermissions.ANALYTICS_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("days", "number", "Look-ahead in days (default 90)", false)); }
        @Override public Object execute(Map<String, Object> args, Principal caller) {
            int days = args.get("days") instanceof Number x ? Math.max(1, Math.min(730, x.intValue())) : 90;
            return Map.of("days", days, "contracts", kit.contracts().expiring(days));
        }
    }

    @Component
    public static class RiskOverviewTool implements AiTool {
        private final SrcKit kit;
        public RiskOverviewTool(SrcKit kit) { this.kit = kit; }
        @Override public String name() { return "src.risk_overview"; }
        @Override public String description() { return "Supplier risk ranking: score, tier and the signals behind it (financial, country, performance, compliance, dependency). Scores come from the configured rules, not from a rating agency."; }
        @Override public String requiredPermission() { return SrcPermissions.ANALYTICS_READ; }
        @Override public List<Param> parameters() { return List.of(); }
        @Override public Object execute(Map<String, Object> args, Principal caller) { return Map.of("suppliers", kit.performance().riskOverview()); }
    }
}
