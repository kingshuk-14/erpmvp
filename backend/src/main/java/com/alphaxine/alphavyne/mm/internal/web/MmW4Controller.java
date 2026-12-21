package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.mm.internal.service.MmW4Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 Materials: evaluated receipt settlement drafts, revaluation proposal, movement simulation. */
@RestController
@RequestMapping("/api/mm/w4")
public class MmW4Controller {
    private final MmW4Service svc;
    private final OrgDirectory org;

    public MmW4Controller(MmW4Service svc, OrgDirectory org) { this.svc = svc; this.org = org; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + "."); }

    @GetMapping("/ers/proposal")
    @RequirePermission(MmW4.P_ERS_RUN)
    public List<Map<String, Object>> ersProposal(@RequestParam("company") String company) { scope(company); return svc.ersProposal(company); }

    @PostMapping("/ers/{goodsReceipt}/draft")
    @RequirePermission(MmW4.P_ERS_RUN)
    public Map<String, Object> ersDraft(@PathVariable("goodsReceipt") String goodsReceipt) { return Data.mapOf("invoice", svc.ersCreate(goodsReceipt, CurrentUser.require())); }

    public record RevalRequest(String company, String plant, Boolean create) {}

    @PostMapping("/revaluation-proposal")
    @RequirePermission(MmW4.P_REVAL_PROPOSE)
    public Map<String, Object> reval(@RequestBody RevalRequest r) {
        scope(r.company());
        return svc.revalProposal(r.company(), r.plant(), org.companyCurrency(r.company()).orElseThrow(() -> new PlatformException.Invalid("Company code " + r.company() + " has no currency.")), Boolean.TRUE.equals(r.create()), CurrentUser.require());
    }

    public record SimulateRequest(String company, String movementType, String plant, String material, Long amount, String date) {}

    @PostMapping("/movements/simulate")
    @RequirePermission(MmW4.P_SIMULATE)
    public Map<String, Object> simulate(@RequestBody SimulateRequest r) {
        scope(r.company());
        return svc.simulateMovement(r.company(), r.movementType(), r.plant(), r.material(), r.amount() == null ? 1 : r.amount(), r.date() == null || r.date().isBlank() ? null : LocalDate.parse(r.date()),
                org.companyCurrency(r.company()).orElseThrow(() -> new PlatformException.Invalid("Company code " + r.company() + " has no currency.")));
    }
}
