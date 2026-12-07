package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.CashApplicationService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tool for cash application: proposes which open customer invoices an incoming amount most likely pays. Read-only; a person applies the receipt. */
@Component
public class FiArAiTools implements AiTool {
    private final CashApplicationService cash;
    private final CompanyService companies;

    public FiArAiTools(CashApplicationService cash, CompanyService companies) { this.cash = cash; this.companies = companies; }

    @Override public String name() { return "fi.suggest_cash_application"; }
    @Override public String description() { return "Suggest which open customer invoices an incoming payment of a given amount should be applied to (rule-based: exact amount, document named in the remittance text, oldest first)."; }
    @Override public String requiredPermission() { return FiPermissions.OPEN_ITEM_READ; }
    @Override public List<Param> parameters() {
        return List.of(new Param("customer", "string", "Customer business partner number", true), new Param("amount", "string", "Amount received, e.g. 1250.50", true),
                new Param("reference", "string", "Bank remittance text", false), new Param("companyCode", "string", "Company code; default = the first you may access", false));
    }

    @Override
    public Object execute(Map<String, Object> args, Principal caller) {
        String cc = FiMoreAiTools.company(args, caller, companies);
        String customer = args.get("customer") instanceof String c && !c.isBlank() ? c.trim() : null;
        if (customer == null || args.get("amount") == null) return Map.of("error", "Give the customer number and the amount.");
        long minor;
        try { minor = new BigDecimal(String.valueOf(args.get("amount")).trim()).movePointRight(2).longValueExact(); } catch (RuntimeException e) { throw new PlatformException.Invalid("The amount must be a number with at most 2 decimals."); }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", cc); out.put("customer", customer); out.put("amountMinor", minor);
        out.put("suggestions", cash.suggest(cc, customer, minor, args.get("reference") instanceof String r ? r : null));
        out.put("note", "Proposals only. Apply the receipt in Finance, Customer receipts.");
        return out;
    }
}
