package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.api.LedgerQueries;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tool fi.get_trial_balance: read-only summary of the trial balance, offered only with fi.report.read. */
@Component
public class FiAiTools implements AiTool {
    private final LedgerQueries queries;
    private final CompanyService companies;

    public FiAiTools(LedgerQueries queries, CompanyService companies) {
        this.queries = queries;
        this.companies = companies;
    }

    @Override public String name() { return "fi.get_trial_balance"; }

    @Override public String description() { return "Summarise the trial balance (totals, balance check, largest accounts) for IND_AS or US_GAAP."; }

    @Override public String requiredPermission() { return FiPermissions.REPORT_READ; }

    @Override public List<Param> parameters() {
        return List.of(new Param("companyCode", "string", "Company code; default = the first company code you may access", false),
                new Param("framework", "string", "IND_AS (default) or US_GAAP", false),
                new Param("asOf", "date", "YYYY-MM-DD; default = all postings", false));
    }

    @Override
    public Object execute(Map<String, Object> args, Principal caller) {
        String fw = args.get("framework") instanceof String s ? s : "IND_AS";
        LocalDate asOf = null;
        if (args.get("asOf") instanceof String d && !d.isBlank()) {
            try { asOf = LocalDate.parse(d); }
            catch (DateTimeParseException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("asOf must be YYYY-MM-DD"); }
        }
        String cc = args.get("companyCode") instanceof String c && !c.isBlank() ? c.trim() : null;
        if (cc == null) {
            cc = companies.companies().stream().map(x -> x.code()).filter(x -> caller.canAccess(Principal.SCOPE_COMPANY_CODE, x)).findFirst()
                    .orElseThrow(() -> new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("No company code is set up in Finance, or none is in your scope."));
        }
        if (!caller.canAccess(Principal.SCOPE_COMPANY_CODE, cc)) {
            throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to company code " + cc + ".");
        }
        LedgerQueries.TrialBalanceSummary t = queries.trialBalance(cc, fw, asOf);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", t.companyCode());
        out.put("framework", t.framework());
        out.put("asOf", t.asOf() == null ? null : t.asOf().toString());
        out.put("currency", t.currency());
        out.put("accountCount", (long) t.accountCount());
        out.put("totalDebit", t.totalDebit());
        out.put("totalCredit", t.totalCredit());
        out.put("balanced", t.balanced());
        List<Object> top = new ArrayList<>();
        for (LedgerQueries.AccountBalance b : t.largest()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", b.code()); m.put("name", b.name()); m.put("debit", b.debit()); m.put("credit", b.credit());
            top.add(m);
        }
        out.put("largestAccounts", top);
        return out;
    }
}
