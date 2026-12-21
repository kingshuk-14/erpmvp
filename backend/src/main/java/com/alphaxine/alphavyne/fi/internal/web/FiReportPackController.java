package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.internal.service.ReportPackService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Per-country report packs (FI-012). */
@RestController
@RequestMapping("/api/finance/packs")
public class FiReportPackController {
    private final ReportPackService packs;

    public FiReportPackController(ReportPackService packs) { this.packs = packs; }

    @GetMapping("")
    @RequirePermission("fi.report.read")
    public List<ReportPackService.PackInfo> list(@RequestParam(name = "company") String company) {
        CompanyScope.require(company);
        return packs.packs(company);
    }

    @GetMapping("/{code}/run")
    @RequirePermission("fi.report.read")
    public ReportPackService.PackRun run(@PathVariable("code") String code, @RequestParam(name = "company") String company, @RequestParam(name = "from") String from, @RequestParam(name = "to") String to) {
        CompanyScope.require(company);
        return packs.run(company, code, LocalDate.parse(from), LocalDate.parse(to));
    }

    @GetMapping("/{code}/export")
    @RequirePermission("fi.report.read")
    public java.util.Map<String, Object> export(@PathVariable("code") String code, @RequestParam(name = "company") String company, @RequestParam(name = "from") String from, @RequestParam(name = "to") String to) {
        CompanyScope.require(company);
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("filename", code + ".csv", "mediaType", "text/csv", "content", packs.csv(packs.run(company, code, LocalDate.parse(from), LocalDate.parse(to))));
    }
}
