package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.sd.api.SdCostingPermissions;
import com.alphaxine.alphavyne.sd.internal.service.QuoteCostingService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Quote costing suggestion (SD-010). */
@RestController
@RequestMapping("/api/sd/quote-costing")
public class SdCostingController {
    private final QuoteCostingService costing;

    public SdCostingController(QuoteCostingService costing) { this.costing = costing; }

    @GetMapping("")
    @RequirePermission(SdCostingPermissions.COSTING_READ)
    public Map<String, Object> suggest(@RequestParam("material") String material, @RequestParam(name = "customer", required = false) String customer, @RequestParam(name = "qty", required = false) String qty,
                                       @RequestParam(name = "grade", required = false) String grade, @RequestParam(name = "company", required = false) String company) {
        if (company != null && !company.isBlank() && !CurrentUser.require().canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_COMPANY_CODE, company)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to company code " + company + ".");
        return costing.suggest(material, customer, qty, null, grade, company == null || company.isBlank() ? null : company);
    }

    /** Prices one line of a draft quotation from the suggestion. Needs both the costing permission (it reads cost and margin) and the right to edit quotations. */
    @PostMapping("/apply")
    @RequirePermission("sd.quotation.create")
    public Doc apply(@RequestBody Map<String, Object> body) {
        var by = CurrentUser.require();
        if (!by.has(SdCostingPermissions.COSTING_READ)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("Pricing from costing advice needs the permission " + SdCostingPermissions.COSTING_READ + ".");
        return costing.applyToQuotation(Data.str(body, "quotation"), Data.lng(body, "line"), by.username());
    }
}
