package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiAssetPermissions;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.service.AccountAliasService;
import com.alphaxine.alphavyne.fi.internal.service.AccrualEngine;
import com.alphaxine.alphavyne.fi.internal.service.AssetScheduleService;
import com.alphaxine.alphavyne.fi.internal.service.CashApplicationService;
import com.alphaxine.alphavyne.fi.internal.service.PaymentTermsService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 Finance reads: asset movement schedule and depreciation forecast (FI-114), payment-terms due schedule (FI-055), dunning notice (FI-082). */
@RestController
@RequestMapping("/api/finance/a1")
public class FiA1Controller {
    private final AssetScheduleService schedule;
    private final PaymentTermsService terms;
    private final SubledgerService subledger;
    private final ConfigApi config;
    private final CashApplicationService cash;
    private final DocEngine engine;
    private final AccountAliasService aliases;
    private final AccrualEngine accruals;

    public FiA1Controller(AssetScheduleService schedule, PaymentTermsService terms, SubledgerService subledger, ConfigApi config, CashApplicationService cash, DocEngine engine, AccountAliasService aliases, AccrualEngine accruals) {
        this.accruals = accruals; this.aliases = aliases; this.schedule = schedule; this.terms = terms; this.subledger = subledger; this.config = config; this.cash = cash; this.engine = engine;
    }

    @GetMapping("/assets/schedule")
    @RequirePermission(FiA1.P_ASSET_SCHEDULE_READ)
    public Map<String, Object> assetSchedule(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return schedule.schedule(CompanyScope.require(company), from, to);
    }

    @GetMapping("/assets/forecast")
    @RequirePermission(FiA1.P_ASSET_SCHEDULE_READ)
    public Map<String, Object> assetForecast(@RequestParam("company") String company, @RequestParam("start") String start, @RequestParam(name = "months", defaultValue = "12") int months) {
        CompanyScope.require(company);
        try { return schedule.forecast(company, YearMonth.parse(start), months); }
        catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Start must look like 2026-11."); }
    }

    /** Due date of every open item of the sub-ledger with the term that decided it (the company-wide days when the master is off or the partner has no term). */
    @GetMapping("/terms/due-schedule")
    @RequirePermission(FiA1.P_TERMS_READ)
    public List<Map<String, Object>> dueSchedule(@RequestParam("company") String company, @RequestParam("type") String type, @RequestParam(name = "partner", required = false) String partner,
                                                 @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        CompanyScope.require(company);
        if (!"AP".equals(type) && !"AR".equals(type)) throw new PlatformException.Invalid("Type must be AP or AR.");
        long days = config.number("AR".equals(type) ? FiConfigKeys.AR_TERMS_DAYS : FiConfigKeys.PAYMENT_TERMS_DAYS, company);
        return terms.schedule(company, type, partner, subledger.openItems(company, type, partner == null || partner.isBlank() ? null : partner, true), days, asOf);
    }

    /** The printable notice of one customer of a dunning run (plain text and lines; fees and interest as recorded, nothing posted). */
    @GetMapping("/dunning/{run}/notice")
    @RequirePermission(FiA1.P_DUNNING_NOTICE)
    public Map<String, Object> notice(@PathVariable("run") String run, @RequestParam("customer") String customer) {
        var d = engine.get("fi", FiDocTypes.DUNNINGRUN, run, CurrentUser.require());
        CompanyScope.require(d.companyCode());
        return cash.notice(d, customer);
    }

    /** Resolves a legacy, group or country account number to the account of the operational chart (read-only). */
    @GetMapping("/accounts/resolve")
    @RequirePermission(FiA1.P_ALIAS_READ)
    public Map<String, Object> resolveAlias(@RequestParam(name = "chart", required = false) String chart, @RequestParam("number") String number) { return aliases.resolve(chart, number); }

    private static YearMonth period(String p) {
        try { return YearMonth.parse(p); } catch (java.time.format.DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Give the period as 2026-04."); }
    }

    /** What a run of the period would post (templates due, amounts, skipped with the reason, already posted). Writes nothing. */
    @GetMapping("/accruals/due")
    @RequirePermission(FiA1.P_RECURRING_RUN)
    public List<AccrualEngine.Due> accrualsDue(@RequestParam("company") String company, @RequestParam("period") String period) { return accruals.due(CompanyScope.require(company), period(period)); }

    /** Posts the recurring entries, accruals and deferrals due in the period (needs fi.accrual.engine_enabled); a template already posted for the period is left alone. */
    @PostMapping("/accruals/run")
    @RequirePermission(FiA1.P_RECURRING_RUN)
    public List<Map<String, Object>> accrualsRun(@RequestParam("company") String company, @RequestParam("period") String period) {
        if (!accruals.enabled()) throw new PlatformException.Invalid("The accrual engine is switched off (configuration fi.accrual.engine_enabled).");
        return accruals.run(CompanyScope.require(company), period(period), CurrentUser.username(), "RUN");
    }

    @GetMapping("/accruals/report")
    @RequirePermission(FiA1.P_ACCRUAL_REPORT)
    public Map<String, Object> accrualsReport(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "object", required = false) String object) {
        return accruals.reportByObject(CompanyScope.require(company), from == null ? null : period(from), to == null ? null : period(to), object);
    }
}
