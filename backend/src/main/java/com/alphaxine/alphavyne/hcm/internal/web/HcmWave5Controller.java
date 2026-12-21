package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.hcm.api.WorkforceSupplyApi;
import com.alphaxine.alphavyne.hcm.internal.service.ClockService;
import com.alphaxine.alphavyne.hcm.internal.service.HcmCore;
import com.alphaxine.alphavyne.hcm.internal.service.PdfText;
import com.alphaxine.alphavyne.hcm.internal.service.RecruitingService;
import com.alphaxine.alphavyne.hcm.internal.service.WorkforceService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** Wave 5 HCM endpoints: offer letter PDF, punches to timesheet, labour hours, career-site funnel, supply, site-access withdrawal. */
@RestController
@RequestMapping("/api/hcm")
public class HcmWave5Controller {
    private final HcmCore core;
    private final RecruitingService recruiting;
    private final ClockService clock;
    private final LabourHoursApi labour;
    private final WorkforceService workforce;

    public HcmWave5Controller(HcmCore core, RecruitingService recruiting, ClockService clock, LabourHoursApi labour, WorkforceService workforce) { this.core = core; this.recruiting = recruiting; this.clock = clock; this.labour = labour; this.workforce = workforce; }

    /** The offer letter as a PDF (base64 in JSON so the same call works through the generated client). Text only: no signature, no company letterhead (A-22, A-26). */
    @GetMapping("/offers/{number}/letter.pdf")
    @RequirePermission("hcm.offer.read")
    public Map<String, Object> offerLetterPdf(@PathVariable("number") String number) {
        Doc o = core.store().find("OFFER", number).orElseThrow(() -> new PlatformException.NotFound("Offer " + number + " not found."));
        byte[] pdf = PdfText.render("Offer of employment " + number, recruiting.letter(o));
        return Data.mapOf("offer", number, "status", o.status(), "filename", "offer-" + number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(pdf));
    }

    /** Click-to-sign acceptance evidence of an offer, with the digest re-checked against the stored letter (A-602). */
    @GetMapping("/offers/{number}/acceptance")
    @RequirePermission("hcm.offer.read")
    public Map<String, Object> offerAcceptance(@PathVariable("number") String number) { return recruiting.verifyAcceptance(number); }

    @PostMapping("/punches/to-timesheet")
    @RequirePermission("hcm.timesheet.submit")
    public Map<String, Object> punchesToTimesheet(@RequestBody Map<String, Object> body) {
        return clock.toTimesheet(Data.str(body, "employee"), Data.str(body, "weekStart"), CurrentUser.require());
    }

    @GetMapping("/labour-hours")
    @RequirePermission(HcmPermissions.LABOUR_READ)
    public List<LabourHoursApi.Entry> labourHours(@RequestParam(name = "activity", required = false) String activity, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return labour.approvedHours(activity, from == null ? null : LocalDate.parse(from), to == null ? null : LocalDate.parse(to));
    }

    @GetMapping("/careersites/{number}/funnel")
    @RequirePermission("hcm.careersite.read")
    public Map<String, Object> funnel(@PathVariable("number") String number) { return recruiting.careerSiteFunnel(number); }

    @GetMapping("/analytics/supply")
    @RequirePermission(HcmPermissions.PLANNING_READ)
    public List<WorkforceSupplyApi.PositionSupply> supply(@RequestParam("company") String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return workforce.supply(company);
    }

    @PostMapping("/workforce/revoke-expired-access")
    @RequirePermission(HcmPermissions.WORKFORCE_MANAGE)
    public List<Map<String, Object>> revokeExpired() { return workforce.revokeExpiredAccess(CurrentUser.require()); }
}
