package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bank reconciliation position: outstanding book items and open statement lines (read-only). */
@RestController
@RequestMapping("/api/finance/bank")
public class FiBankController {
    private final BankReconciliationService bank;

    public FiBankController(BankReconciliationService bank) { this.bank = bank; }

    @GetMapping("/position")
    @RequirePermission(FiDocTypes.BANKSTMT_READ)
    public Map<String, Object> position(@RequestParam("company") String company) { return bank.position(CompanyScope.require(company)); }
}
