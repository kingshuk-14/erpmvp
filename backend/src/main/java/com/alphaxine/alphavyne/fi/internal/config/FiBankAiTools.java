package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tool: where bank reconciliation stands (posted receipts and payments not yet on a statement, open and parked statement lines). Read-only. */
@Component
public class FiBankAiTools implements AiTool {
    private final BankReconciliationService bank;
    private final CompanyService companies;

    public FiBankAiTools(BankReconciliationService bank, CompanyService companies) { this.bank = bank; this.companies = companies; }

    @Override public String name() { return "fi.bank_reconciliation_position"; }
    @Override public String description() { return "Show the bank reconciliation position of a company: posted customer receipts and payment-run payments that are not on any imported bank statement yet, and statement lines still open or parked."; }
    @Override public String requiredPermission() { return FiDocTypes.BANKSTMT_READ; }
    @Override public List<Param> parameters() { return List.of(new Param("companyCode", "string", "Company code; default = the first you may access", false)); }

    @Override
    public Object execute(Map<String, Object> args, Principal caller) {
        return bank.position(FiMoreAiTools.company(args, caller, companies));
    }
}
