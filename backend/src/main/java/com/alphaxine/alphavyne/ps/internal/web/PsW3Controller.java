package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import com.alphaxine.alphavyne.ps.internal.service.PsSettlementService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave W3 Project System reads. Each project report goes through the document engine first so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps/w3")
public class PsW3Controller {
    private final DocEngine engine;
    private final PsSettlementService settlement;
    private final com.alphaxine.alphavyne.ps.internal.service.PsCrossRechargeService recharge;
    private final com.alphaxine.alphavyne.ps.internal.service.PsFxMarginService fx;
    private final java.time.Clock clock;
    private final com.alphaxine.alphavyne.ps.internal.service.PsOverheadService overhead;

    public PsW3Controller(DocEngine engine, PsSettlementService settlement, com.alphaxine.alphavyne.ps.internal.service.PsCrossRechargeService recharge, com.alphaxine.alphavyne.ps.internal.service.PsFxMarginService fx, java.time.Clock clock, com.alphaxine.alphavyne.ps.internal.service.PsOverheadService overhead) { this.overhead = overhead; this.engine = engine; this.settlement = settlement; this.recharge = recharge; this.fx = fx; this.clock = clock; }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    static LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/projects/{number}/settlement-preview")
    @RequirePermission(PsW3.P_SETTLEMENT_REPORT)
    public Map<String, Object> settlementPreview(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf, @RequestParam(name = "profile", required = false) String profile) {
        project(number);
        return settlement.preview(number, date(asOf), profile == null || profile.isBlank() ? null : profile);
    }

    @GetMapping("/projects/{number}/cross-recharge")
    @RequirePermission(PsW3.P_RECHARGE_READ)
    public Map<String, Object> crossRecharge(@PathVariable("number") String number, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        project(number);
        return recharge.report(number, date(from), date(to));
    }

    @org.springframework.web.bind.annotation.PostMapping("/projects/{number}/cross-recharge/draft")
    @RequirePermission(PsW3.P_RECHARGE_DRAFT)
    public Map<String, Object> crossRechargeDraft(@PathVariable("number") String number, @org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        project(number);
        return recharge.draft(number, date(com.alphaxine.alphavyne.platform.common.records.Data.str(body, "from")), date(com.alphaxine.alphavyne.platform.common.records.Data.str(body, "to")), com.alphaxine.alphavyne.platform.common.records.Data.str(body, "postingDate"), CurrentUser.require());
    }

    @GetMapping("/projects/{number}/fx-result")
    @RequirePermission(PsW3.P_FX_READ)
    public Map<String, Object> fxResult(@PathVariable("number") String number, @RequestParam("currency") String currency, @RequestParam(name = "asOf", required = false) String asOf) {
        project(number);
        return fx.report(number, currency, date(asOf), LocalDate.now(clock));
    }

    @GetMapping("/projects/{number}/overhead")
    @RequirePermission(PsW3.P_OVERHEAD_READ)
    public Map<String, Object> overheadPreview(@PathVariable("number") String number, @RequestParam(name = "to", required = false) String to) {
        project(number);
        return overhead.calculate(number, date(to));
    }
}
