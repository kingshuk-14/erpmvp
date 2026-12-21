package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdW4;
import com.alphaxine.alphavyne.sd.internal.service.SdW4Output;
import com.alphaxine.alphavyne.sd.internal.service.SdW4Service;
import java.time.LocalDate;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 Sales: delivery proposal (SD-048), packing list and labels (SD-052), profitability (SD-079). */
@RestController
@RequestMapping("/api/sd/w4")
public class SdW4Controller {
    private final SdW4Service svc;
    private final SdW4Output output;
    private final OrgDirectory org;

    public SdW4Controller(SdW4Service svc, SdW4Output output, OrgDirectory org) { this.svc = svc; this.output = output; this.org = org; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + "."); }

    private static LocalDate date(String s) { return s == null || s.isBlank() ? null : LocalDate.parse(s); }

    @GetMapping("/delivery-proposal")
    @RequirePermission(SdW4.P_PROPOSAL)
    public Map<String, Object> proposal(@RequestParam("company") String company, @RequestParam(value = "plant", required = false) String plant, @RequestParam(value = "asOf", required = false) String asOf) {
        scope(company);
        return svc.deliveryProposal(company, plant == null || plant.isBlank() ? null : plant, date(asOf));
    }

    @GetMapping("/profitability")
    @RequirePermission(SdW4.P_PROFITABILITY)
    public Map<String, Object> profitability(@RequestParam("company") String company, @RequestParam(value = "by", defaultValue = "CUSTOMER") String by, @RequestParam(value = "from", required = false) String from, @RequestParam(value = "to", required = false) String to) {
        scope(company);
        return svc.profitability(company, Arrays.stream(by.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(), date(from), date(to), org.companyCurrency(company).orElse(null));
    }

    private static Map<String, Object> pdf(byte[] bytes, String name) { return Data.mapOf("filename", name, "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(bytes)); }

    @GetMapping("/deliveries/{delivery}/packing-list/pdf")
    @RequirePermission(SdW4.P_PAPERWORK)
    public Map<String, Object> packingList(@PathVariable("delivery") String delivery) { return pdf(output.packingListPdf(delivery), "packing-list-" + delivery + ".pdf"); }

    @GetMapping("/deliveries/{delivery}/labels/pdf")
    @RequirePermission(SdW4.P_PAPERWORK)
    public Map<String, Object> labels(@PathVariable("delivery") String delivery) { return pdf(output.labelsPdf(delivery), "labels-" + delivery + ".pdf"); }
}
