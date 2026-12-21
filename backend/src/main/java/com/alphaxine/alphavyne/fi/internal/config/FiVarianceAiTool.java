package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.FiB2Service;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Copilot tool (FI-161): where the largest differences between the G/L budget and the actual are, account by account, for a fiscal year and a range of its months. It ranks the accounts by the size of the
 * difference and states the figures in plain words; it does not guess a cause (the cause is what the person finds out). Read only; the same permission and company scope as the budget report.
 */
@Component
public class FiVarianceAiTool implements AiTool {
    private final FiB2Service b2;
    private final CompanyService companies;

    public FiVarianceAiTool(FiB2Service b2, CompanyService companies) { this.b2 = b2; this.companies = companies; }

    @Override public String name() { return "fi.explain_variance"; }
    @Override public String description() { return "List the accounts with the largest difference between the G/L budget and the actual for a fiscal year and a range of its months, with the figures in words. Gives the facts; it does not guess the cause."; }
    @Override public String requiredPermission() { return FiB2.P_BUDGET_READ; }
    @Override public List<Param> parameters() {
        return List.of(new Param("companyCode", "string", "Company code; default = the first you may access", false), new Param("year", "number", "The year the fiscal year starts in", true),
                new Param("fromMonth", "number", "First fiscal month, 1 to 12 (default 1)", false), new Param("toMonth", "number", "Last fiscal month, 1 to 12 (default 12)", false), new Param("top", "number", "How many accounts (default 5, at most 20)", false));
    }

    private static int num(Map<String, Object> a, String k, int d) { return a.get(k) instanceof Number n ? n.intValue() : d; }

    @Override
    @SuppressWarnings("unchecked")
    public Object execute(Map<String, Object> args, Principal caller) {
        String company = FiMoreAiTools.company(args, caller, companies);
        if (!(args.get("year") instanceof Number)) throw new PlatformException.Invalid("Give the year.");
        int year = num(args, "year", 0), from = num(args, "fromMonth", 1), to = num(args, "toMonth", 12), top = Math.max(1, Math.min(20, num(args, "top", 5)));
        Map<String, Object> r = b2.budgetVsActual(company, Ledger.IND_AS, year, from, to);
        if (!Boolean.TRUE.equals(r.get("budgetEnabled"))) return Data.mapOf("companyCode", company, "available", false, "message", "G/L budgets are not switched on (fi.budget.gl_enabled), so there is no budget to compare with.");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> x : (List<Map<String, Object>>) r.get("rows")) if ("INCOME".equals(x.get("type")) || "EXPENSE".equals(x.get("type")) || Data.lng(x, "budget") != 0) rows.add(x);   // balance sheet accounts without a budget are not part of a budget variance
        rows.sort(Comparator.comparingLong((Map<String, Object> x) -> Math.abs(Data.lng(x, "variance"))).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> x : rows.subList(0, Math.min(top, rows.size()))) {
            long v = Data.lng(x, "variance");
            if (v == 0) continue;
            String over = v > 0 ? "above" : "below";
            out.add(Data.mapOf("account", x.get("account"), "name", x.get("name"), "budget", x.get("budget"), "actual", x.get("actual"), "variance", v,
                    "statement", "Account " + x.get("account") + " " + x.get("name") + ": actual " + x.get("actual") + " is " + Math.abs(v) + " " + over + " the budget of " + x.get("budget") + " (minor units)."));
        }
        return Data.mapOf("companyCode", company, "year", (long) year, "fromMonth", (long) from, "toMonth", (long) to, "available", true, "currency", r.get("currency"), "accounts", out,
                "note", "Differences are actual minus budget. The cause is not known to the system: check the postings of the account for the months.");
    }
}
