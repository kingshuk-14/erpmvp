package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmW3Permissions;
import com.alphaxine.alphavyne.hcm.internal.service.HcmW3Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HCM gap wave 3: comp-off expiry, pre-boarding link, nurturing campaign run and report, country data report. */
@RestController
@RequestMapping("/api/hcm/w3")
public class HcmW3Controller {
    private final HcmW3Service service;

    public HcmW3Controller(HcmW3Service service) { this.service = service; }

    @PostMapping("/compoff/expire")
    @RequirePermission(HcmW3Permissions.COMPOFF_EXPIRE)
    public Map<String, Object> expire(@RequestParam(name = "dryRun", defaultValue = "true") boolean dryRun) { return service.expireCompOff(CurrentUser.require().username(), dryRun); }

    @PostMapping("/onboarding/{onboarding}/link")
    @RequirePermission(HcmW3Permissions.PREBOARD_LINK)
    public Map<String, Object> link(@PathVariable("onboarding") String onboarding) { return service.preboardLink(onboarding, CurrentUser.require()); }

    @PostMapping("/onboarding/{onboarding}/link/revoke")
    @RequirePermission(HcmW3Permissions.PREBOARD_LINK)
    public Map<String, Object> revoke(@PathVariable("onboarding") String onboarding) { return service.preboardRevoke(onboarding, CurrentUser.require()); }

    @PostMapping("/campaigns/run")
    @RequirePermission(HcmW3Permissions.JOB_RUN)
    public Map<String, Object> runCampaigns() { return service.runCampaigns(CurrentUser.require().username()); }

    @GetMapping("/campaigns/report")
    @RequirePermission(HcmW3Permissions.CAMPAIGN_REPORT)
    public List<Map<String, Object>> campaignReport() { return service.campaignReport(); }

    @GetMapping("/countrydata/gaps")
    @RequirePermission(HcmW3Permissions.COUNTRY_REPORT)
    public Map<String, Object> countryGaps(@RequestParam(name = "country", required = false) String country) { return service.countryDataGaps(country, CurrentUser.require()); }

    @GetMapping("/letters/{number}/pdf")
    @RequirePermission(HcmW3Permissions.LETTER_GENERATE)
    public Map<String, Object> letter(@PathVariable("number") String number) {
        byte[] pdf = service.letterPdf(number, CurrentUser.require());
        return Map.of("letter", number, "filename", "letter-" + number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(pdf));
    }

    @GetMapping("/retention/report")
    @RequirePermission(HcmW3Permissions.RETENTION_REPORT)
    public Map<String, Object> retention() { return service.retentionReport(CurrentUser.require()); }

    @GetMapping("/employeemaster/gaps")
    @RequirePermission(HcmW3Permissions.MASTER_GAPS)
    public Map<String, Object> masterGaps() { return service.masterGaps(CurrentUser.require()); }

    @GetMapping("/sessions/{number}/ics")
    @RequirePermission("hcm.session.read")
    public Map<String, Object> sessionInvitation(@PathVariable("number") String number) { return service.sessionIcs(number); }

    @GetMapping("/leave/ics")
    @RequirePermission("hcm.self.read")
    public Map<String, Object> myLeave(@RequestParam("from") String from, @RequestParam("to") String to) { return service.myLeaveIcs(CurrentUser.require(), java.time.LocalDate.parse(from), java.time.LocalDate.parse(to)); }
}
