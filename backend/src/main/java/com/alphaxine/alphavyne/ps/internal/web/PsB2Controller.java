package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsB2;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.PsB2Service;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 Project System reads: status report (screen and PDF), programme roll-up, version comparison. Each goes through the document engine first so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps/b2")
public class PsB2Controller {
    private final DocEngine engine;
    private final PsB2Service service;
    private final ConfigApi config;

    public PsB2Controller(DocEngine engine, PsB2Service service, ConfigApi config) { this.engine = engine; this.service = service; this.config = config; }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    private static LocalDate day(String s) {
        try { return s == null || s.isBlank() ? LocalDate.now() : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/projects/{number}/status-report")
    @RequirePermission(PsB2.P_STATUS_READ)
    public Map<String, Object> status(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf) { project(number); return service.statusReport(number, day(asOf)); }

    @GetMapping("/projects/{number}/status-report.pdf")
    @RequirePermission(PsB2.P_STATUS_PRINT)
    public Map<String, Object> statusPdf(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf) {
        Doc p = project(number);
        byte[] pdf = service.statusPdf(number, day(asOf), p.companyCode(), config.string("fi.output.company_name", p.companyCode()), config.string("fi.output.footer", p.companyCode()));
        return Data.mapOf("filename", "project-status-" + number + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(pdf));
    }

    @GetMapping("/programmes/{number}/rollup")
    @RequirePermission(PsB2.P_PROGRAMME_READ)
    public Map<String, Object> programme(@PathVariable("number") String number) { project(number); return service.programme(number); }

    @GetMapping("/versions/{number}/compare")
    @RequirePermission(PsB2.P_VERSION_COMPARE)
    public Map<String, Object> compare(@PathVariable("number") String number) { engine.get("ps", PsB2.VERSION, number, CurrentUser.require()); return service.compareVersion(number); }
}
