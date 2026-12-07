package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.sd.internal.service.ContractService;
import com.alphaxine.alphavyne.sd.internal.service.RecurringBillingRunner;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Call-off tracking of a contract (SD-003). The document itself goes through the generic /api/sd/docs/CONTRACT endpoints. */
@RestController
@RequestMapping("/api/sd/contracts")
public class SdContractController {
    private final ContractService contracts;
    private final DocEngine engine;
    private final RecurringBillingRunner runner;

    public SdContractController(ContractService contracts, DocEngine engine, RecurringBillingRunner runner) {
        this.runner = runner;
        this.contracts = contracts;
        this.engine = engine;
    }

    @GetMapping("/{number}/status")
    @RequirePermission("sd.contract.read")
    public Map<String, Object> status(@PathVariable("number") String number) {
        engine.get("sd", SdExt.CONTRACT, number, CurrentUser.require()); // company scope and read permission
        return contracts.status(number);
    }

    public record RunRequest(String asOf) {}

    /** Bills every recurring plan with periods due (SD-004); each plan commits or fails alone. The caller needs the billing permission and the company scope of each plan (the engine checks both). */
    @PostMapping("/recurring/run")
    @RequirePermission("sd.subscription.bill")
    public List<RecurringBillingRunner.Result> runRecurring(@RequestBody RunRequest r) {
        return runner.run(r == null || r.asOf() == null || r.asOf().isBlank() ? LocalDate.now() : LocalDate.parse(r.asOf()), CurrentUser.require());
    }
}
