package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.internal.service.SdB2Billing;
import com.alphaxine.alphavyne.sd.internal.service.SdB2Pricing;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 endpoints of Sales: billing due list, collective billing run, pro forma, and the price mass change. */
@RestController
@RequestMapping("/api/sd/b2")
public class SdB2Controller {
    private final SdB2Billing billing;
    private final SdB2Pricing pricing;
    private final ConfigApi config;

    public SdB2Controller(SdB2Billing billing, SdB2Pricing pricing, ConfigApi config) { this.billing = billing; this.pricing = pricing; this.config = config; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("No access to company code " + company + "."); }

    @GetMapping("/billing/due")
    @RequirePermission(SdB2.P_DUE_LIST)
    public Map<String, Object> due(@RequestParam("company") String company, @RequestParam(value = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, @RequestParam(value = "customer", required = false) String customer) {
        scope(company);
        return billing.dueList(company, asOf, customer);
    }

    public record RunBody(String company, String asOf, String customer, Boolean preview) {}

    @PostMapping("/billing/run")
    @RequirePermission(SdB2.P_RUN)
    public Map<String, Object> run(@RequestBody RunBody b) {
        scope(b.company());
        return billing.run(b.company(), b.asOf() == null || b.asOf().isBlank() ? null : LocalDate.parse(b.asOf()), b.customer(), b.preview() == null || b.preview(), CurrentUser.require());
    }

    @GetMapping("/billing/proforma")
    @RequirePermission(SdB2.P_PROFORMA)
    public Map<String, Object> proForma(@RequestParam("delivery") String delivery) { return billing.proForma(delivery); }

    @GetMapping("/billing/proforma.pdf")
    @RequirePermission(SdB2.P_PROFORMA)
    public Map<String, Object> proFormaPdf(@RequestParam("delivery") String delivery) {
        Map<String, Object> p = billing.proForma(delivery);
        byte[] b = billing.proFormaPdf(p, config.string("fi.output.company_name", null), config.string("fi.output.footer", null));
        return Data.mapOf("filename", "proforma-" + delivery + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(b));
    }

    public record MassBody(String company, String materialPrefix, String customer, String conditionType, Long percentBp, Long addMinor, String effectiveFrom, Boolean preview) {}

    @PostMapping("/conditions/mass-change")
    @RequirePermission(SdB2.P_MASS_CHANGE)
    public Map<String, Object> massChange(@RequestBody MassBody b) {
        return pricing.massChange(new SdB2Pricing.MassChange(b.materialPrefix(), b.customer(), b.conditionType(), b.percentBp(), b.addMinor(), b.effectiveFrom() == null ? null : LocalDate.parse(b.effectiveFrom()), b.preview() == null || b.preview()), CurrentUser.require());
    }
}
