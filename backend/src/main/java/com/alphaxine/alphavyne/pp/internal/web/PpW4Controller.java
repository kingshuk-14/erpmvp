package com.alphaxine.alphavyne.pp.internal.web;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.PpReportService;
import com.alphaxine.alphavyne.pp.internal.service.StockRequirementsService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** Gap wave 4 production endpoints (read only). */
@RestController
@RequestMapping("/api/pp/w4")
public class PpW4Controller {
    private final StockRequirementsService stockReq;
    private final PpReportService reports;

    public PpW4Controller(StockRequirementsService stockReq, PpReportService reports) { this.stockReq = stockReq; this.reports = reports; }

    @GetMapping("/stock-requirements")
    @RequirePermission(PpDocTypes.P_STOCKREQ_READ)
    public Map<String, Object> stockRequirements(@RequestParam("material") String material, @RequestParam("plant") String plant) { return stockReq.list(material, plant, CurrentUser.require()); }

    @GetMapping("/schedule-adherence")
    @RequirePermission(PpDocTypes.P_REPORT_READ)
    public Map<String, Object> adherence(@RequestParam(name = "plant", required = false) String plant) { return reports.scheduleAdherence(plant == null || plant.isBlank() ? null : plant); }
}
