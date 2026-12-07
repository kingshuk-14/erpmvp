package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** AP / AR open items, clearing and the sub-ledger to GL reconciliation. */
@RestController
@RequestMapping("/api/finance/subledger")
public class SubledgerController {
    public record ClearRequest(String companyCode, List<Long> itemIds, String note) {}

    private final SubledgerService service;

    public SubledgerController(SubledgerService service) { this.service = service; }

    @GetMapping("/open-items")
    @RequirePermission(FiPermissions.OPEN_ITEM_READ)
    public List<OpenItem> openItems(@RequestParam(name = "company") String company, @RequestParam(name = "type") String type,
                                    @RequestParam(name = "partner", required = false) String partner,
                                    @RequestParam(name = "all", defaultValue = "false") boolean all) {
        return service.openItems(CompanyScope.require(company), type, partner, !all);
    }

    @PostMapping("/clear")
    @RequirePermission(FiPermissions.OPEN_ITEM_CLEAR)
    @ResponseStatus(HttpStatus.CREATED)
    public Clearing clear(@RequestBody ClearRequest req) {
        return service.clear(CompanyScope.require(req.companyCode()), req.itemIds(), req.note(), CurrentUser.username());
    }

    @GetMapping("/reconciliation")
    @RequirePermission(FiPermissions.RECONCILIATION_READ)
    public List<SubledgerService.ReconRow> reconciliation(@RequestParam(name = "company") String company) {
        return service.reconciliation(CompanyScope.require(company));
    }
}
