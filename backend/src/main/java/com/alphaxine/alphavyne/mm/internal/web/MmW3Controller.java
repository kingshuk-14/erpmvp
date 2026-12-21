package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.internal.service.MmApprovalReminders;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W3 Materials reads and actions: outline agreement consumption and the approval reminder run. */
@RestController
@RequestMapping("/api/mm/w3")
public class MmW3Controller {
    private final MmW3Service svc;
    private final MmApprovalReminders reminders;
    private final ConfigApi config;
    private final Clock clock;

    public MmW3Controller(MmW3Service svc, MmApprovalReminders reminders, ConfigApi config, Clock clock) { this.svc = svc; this.reminders = reminders; this.config = config; this.clock = clock; }

    @GetMapping("/outline/{number}/consumption")
    @RequirePermission(MmW3.P_OUTLINE_REPORT)
    public Map<String, Object> consumption(@PathVariable("number") String number) { return svc.consumption(number); }

    @PostMapping("/approval-reminders/run")
    @RequirePermission(MmW3.P_REMIND_RUN)
    public Map<String, Object> remind(@RequestParam("company") String company) {
        if (!config.bool(MmW3.CFG_REMIND, null)) throw new PlatformException.Conflict("Approval reminders are switched off (configuration " + MmW3.CFG_REMIND + ").");
        return Map.of("published", reminders.sweep(company, Instant.now(clock)));
    }
}
