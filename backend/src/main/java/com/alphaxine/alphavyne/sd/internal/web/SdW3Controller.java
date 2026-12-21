package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdW3;
import com.alphaxine.alphavyne.sd.api.SdW3b;
import com.alphaxine.alphavyne.sd.internal.service.SdW3Billing;
import com.alphaxine.alphavyne.sd.internal.service.SdW3Service;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W3 Sales: copy control, stock-shortage list, packing list, variant check and serial trace. */
@RestController
@RequestMapping("/api/sd/w3")
public class SdW3Controller {
    private final SdW3Service svc;
    private final SdW3Billing billing;

    public SdW3Controller(SdW3Service svc, SdW3Billing billing) { this.svc = svc; this.billing = billing; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + "."); }

    public record CopyRequest(String sourceKind, String number, String targetKind, Map<String, Object> overrides) {}

    public record ConfigRequest(String material, String configuration) {}

    @PostMapping("/copy")
    @RequirePermission(SdW3.P_COPY)
    public Map<String, Object> copy(@RequestBody CopyRequest r) { return svc.copy(r.sourceKind(), r.number(), r.targetKind(), r.overrides(), CurrentUser.require()); }

    @GetMapping("/billing-groups")
    @RequirePermission(SdW3b.P_BILLING_GROUPS)
    public Map<String, Object> billingGroups(@RequestParam("company") String company, @RequestParam(value = "asOf", required = false) String asOf, @RequestParam(value = "customer", required = false) String customer) {
        scope(company);
        return billing.billingGroups(company, asOf == null || asOf.isBlank() ? null : java.time.LocalDate.parse(asOf), customer);
    }

    @GetMapping("/shortage")
    @RequirePermission(SdW3.P_SHORTAGE)
    public Map<String, Object> shortage(@RequestParam("company") String company, @RequestParam(name = "plant", required = false) String plant) { scope(company); return svc.shortage(company, plant); }

    @GetMapping("/deliveries/{delivery}/packing-list")
    @RequirePermission(SdW3.P_PACKING_LIST)
    public Map<String, Object> packingList(@PathVariable("delivery") String delivery) { return svc.packingList(delivery); }

    @PostMapping("/variants/check")
    @RequirePermission(SdW3.P_CONFIGURE)
    public Map<String, Object> check(@RequestBody ConfigRequest r) {
        List<String> errors = new ArrayList<>();
        long sur = svc.checkConfiguration(r.material(), r.configuration(), errors, "");
        return Data.mapOf("valid", errors.isEmpty(), "problems", errors, "surchargePerUnit", sur);
    }

    @GetMapping("/serials/{serial}")
    @RequirePermission(SdW3.P_PACKING_LIST)
    public Map<String, Object> serial(@PathVariable("serial") String serial) { return Data.mapOf("serial", serial, "deliveries", svc.serialTrace(serial)); }
}
