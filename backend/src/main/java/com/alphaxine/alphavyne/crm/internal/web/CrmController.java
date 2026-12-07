package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.crm.internal.service.CampaignAttribution;
import com.alphaxine.alphavyne.crm.internal.service.CrmAccountService;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.crm.internal.service.ForecastService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/crm")
public class CrmController {
    private final CrmFlows flows;
    private final ForecastService forecasts;
    private final CrmAccountService accounts;
    private final CampaignAttribution attribution;

    public CrmController(CrmFlows flows, ForecastService forecasts, CrmAccountService accounts, CampaignAttribution attribution) { this.flows = flows; this.forecasts = forecasts; this.accounts = accounts; this.attribution = attribution; }

    @PostMapping("/leads/convert")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(CrmPermissions.FLOW)
    public Map<String, Object> convert(@RequestBody CrmFlows.ConvertRequest r) { return flows.convertLead(r, CurrentUser.require()); }

    @PostMapping("/leads/{number}/rescore")
    @RequirePermission(CrmPermissions.MODULE_ACCESS)
    public Doc rescore(@PathVariable("number") String number) { return flows.rescore(number, CurrentUser.require()); }

    @PostMapping("/opportunities/handoff")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(CrmPermissions.FLOW)
    public Map<String, Object> handoff(@RequestBody CrmFlows.HandoffRequest r) { return flows.handoff(r, CurrentUser.require()); }

    @GetMapping("/forecast")
    @RequirePermission(CrmPermissions.FORECAST_READ)
    public Map<String, Object> forecast() { return flows.forecast(CurrentUser.require()); }

    @GetMapping("/forecast/attainment")
    @RequirePermission(CrmPermissions.FORECAST_READ)
    public Map<String, Object> attainment(@RequestParam("from") String from, @RequestParam("to") String to) { return forecasts.attainment(from, to, CurrentUser.require()); }

    @GetMapping("/tickets/sla")
    @RequirePermission(CrmPermissions.SLA_READ)
    public List<Map<String, Object>> sla() { return flows.slaOverview(CurrentUser.require()); }

    @GetMapping("/campaigns/{number}/response")
    @RequirePermission(CrmPermissions.CAMPAIGN_RESPONSE_READ)
    public Map<String, Object> campaignResponse(@PathVariable("number") String number) { return flows.campaignResponse(number, CurrentUser.require()); }

    @GetMapping("/customers/{customer}/360")
    @RequirePermission(CrmPermissions.CUSTOMER360_READ)
    public Map<String, Object> customer360(@PathVariable("customer") String customer, @RequestParam(name = "company", required = false) String company) {
        return flows.customer360(customer, company, CurrentUser.require());
    }

    @GetMapping("/customers/{customer}/group")
    @RequirePermission(CrmPermissions.CUSTOMER360_READ)
    public Map<String, Object> group(@PathVariable("customer") String customer, @RequestParam(name = "company", required = false) String company) { return accounts.group(customer, company, CurrentUser.require()); }

    @GetMapping("/customers/{customer}/churn-risk")
    @RequirePermission(CrmPermissions.CHURN_READ)
    public Map<String, Object> churn(@PathVariable("customer") String customer, @RequestParam(name = "company", required = false) String company) { return accounts.churnRisk(customer, company, CurrentUser.require()); }

    @GetMapping("/campaigns/{number}/attribution")
    @RequirePermission(CrmPermissions.CAMPAIGN_RESPONSE_READ)
    public Map<String, Object> campaignAttribution(@PathVariable("number") String number, @RequestParam(name = "model", required = false) String model) { return attribution.campaign(number, model, CurrentUser.require()); }

    @GetMapping("/campaigns/channels")
    @RequirePermission(CrmPermissions.CAMPAIGN_RESPONSE_READ)
    public Map<String, Object> channels(@RequestParam(name = "model", required = false) String model) { return attribution.channels(model, CurrentUser.require()); }
}
