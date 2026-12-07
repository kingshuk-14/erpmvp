package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.mm.internal.service.ContractConsumption;
import com.alphaxine.alphavyne.mm.internal.service.ScheduleFlows;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Contract consumption and release of delivery schedules (MM-004). The schedule documents go through the generic /api/mm/docs/SCHEDULE endpoints. */
@RestController
@RequestMapping("/api/mm")
public class MmScheduleController {
    private final ScheduleFlows flows;
    private final ContractConsumption consumption;

    public MmScheduleController(ScheduleFlows flows, RecordStores stores, ContractPricing contracts, Clock clock) { this.flows = flows; this.consumption = new ContractConsumption(stores, contracts, clock); }

    @GetMapping("/contracts/{number}/consumption")
    @RequirePermission(MmScheduleTypes.CONSUMPTION_READ)
    public Map<String, Object> consumption(@PathVariable("number") String number) { return consumption.status(number); }

    @PostMapping("/schedules/{number}/release")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmScheduleTypes.P_RELEASE)
    public Doc release(@PathVariable("number") String number) { return flows.release(number, CurrentUser.require()); }
}
