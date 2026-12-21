package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW3Currency;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.fi.internal.service.FiTranslationService;
import com.alphaxine.alphavyne.fi.internal.service.NonLeadingLedgerService;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 3 Finance, non-leading ledgers: trial balance, comparison with the leading ledger, chain verification and mirroring. */
@RestController
@RequestMapping("/api/finance/w3/ledgers")
public class FiW3LedgerController {
    private final NonLeadingLedgerService svc;
    private final FiTranslationService translation;

    public FiW3LedgerController(NonLeadingLedgerService svc, FiTranslationService translation) { this.svc = svc; this.translation = translation; }

    private static LocalDate opt(String s) { return s == null || s.isBlank() ? null : FiW3AssetController.date(s); }

    @GetMapping("/trial-balance")
    @RequirePermission(FiW3Ledgers.P_LEDGER_REPORT)
    public Map<String, Object> trialBalance(@RequestParam("company") String company, @RequestParam("ledger") String ledger, @RequestParam(name = "asOf", required = false) String asOf) {
        CompanyScope.require(company); return svc.trialBalance(company, ledger, opt(asOf));
    }

    @GetMapping("/compare")
    @RequirePermission(FiW3Ledgers.P_LEDGER_REPORT)
    public Map<String, Object> compare(@RequestParam("company") String company, @RequestParam("ledger") String ledger, @RequestParam(name = "asOf", required = false) String asOf) {
        CompanyScope.require(company); return svc.compare(company, ledger, opt(asOf));
    }

    @GetMapping("/verify")
    @RequirePermission(FiW3Ledgers.P_LEDGER_VERIFY)
    public Map<String, Object> verify(@RequestParam("company") String company, @RequestParam("ledger") String ledger) { CompanyScope.require(company); return svc.verify(company, ledger); }

    @PostMapping("/mirror")
    @RequirePermission(FiW3Ledgers.P_LEDGER_MIRROR)
    public Map<String, Object> mirror(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        return svc.mirror(company, Data.str(body, "ledger"), opt(Data.str(body, "from")), opt(Data.str(body, "to")), CurrentUser.require());
    }

    @GetMapping("/account-currency")
    @RequirePermission(FiW3Currency.P_ACCOUNT_CURRENCY_REPORT)
    public Map<String, Object> accountCurrency(@RequestParam("company") String company, @RequestParam("account") String account, @RequestParam(name = "asOf", required = false) String asOf) {
        CompanyScope.require(company);
        return translation.accountCurrencyBalances(company, account, opt(asOf), a -> svc.accountCurrencySetting(company, a));
    }

    @GetMapping("/translation")
    @RequirePermission(FiW3Currency.P_TRANSLATION_REPORT)
    public Map<String, Object> translation(@RequestParam("company") String company, @RequestParam("currency") String currency, @RequestParam("asOf") String asOf) {
        CompanyScope.require(company); return translation.translate(company, currency, FiW3AssetController.date(asOf));
    }
}
