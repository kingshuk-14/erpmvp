package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.service.AgingService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Ageing of open receivables or payables per business partner (read-only). */
@RestController
@RequestMapping("/api/finance/aging")
public class FiAgingController {
    private final AgingService aging;

    public FiAgingController(AgingService aging) { this.aging = aging; }

    @GetMapping("")
    @RequirePermission(FiPermissions.OPEN_ITEM_READ)
    public Map<String, Object> aging(@RequestParam("company") String company, @RequestParam("type") String type,
            @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, @RequestParam(name = "buckets", required = false) String buckets) {
        List<Integer> b;
        try { b = buckets == null || buckets.isBlank() ? null : Arrays.stream(buckets.split(",")).map(String::trim).map(Integer::parseInt).toList(); }
        catch (NumberFormatException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Bucket limits must be whole numbers, for example 30,60,90."); }
        return aging.aging(CompanyScope.require(company), type, asOf, b);
    }
}
