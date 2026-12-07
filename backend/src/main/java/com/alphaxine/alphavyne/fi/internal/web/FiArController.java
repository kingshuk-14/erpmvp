package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.CashApplicationService;
import com.alphaxine.alphavyne.fi.internal.service.CustomerStatementService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** FI-AR helpers: rule-based cash-application suggestions (nothing is posted or cleared by this call) and the customer account statement. */
@RestController
@RequestMapping("/api/finance/ar")
public class FiArController {
    private final CashApplicationService cash;
    private final CustomerStatementService statements;

    public FiArController(CashApplicationService cash, CustomerStatementService statements) { this.cash = cash; this.statements = statements; }

    /** Customer account statement (balance forward, open items with days overdue, dunning blocks); read-only. */
    @GetMapping("/statement")
    @com.alphaxine.alphavyne.platform.security.RequirePermission(FiPermissions.OPEN_ITEM_READ)
    public Map<String, Object> statement(@RequestParam("company") String company, @RequestParam("customer") String customer,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return statements.statement(CompanyScope.require(company), customer, from, to);
    }

    @GetMapping("/cash-suggestions")
    @com.alphaxine.alphavyne.platform.security.RequirePermission(FiPermissions.OPEN_ITEM_READ)
    public List<Map<String, Object>> suggestions(@RequestParam("company") String company, @RequestParam("customer") String customer, @RequestParam("amount") long amount,
                                                 @RequestParam(name = "reference", required = false) String reference) {
        return cash.suggest(CompanyScope.require(company), customer, amount, reference);
    }
}
