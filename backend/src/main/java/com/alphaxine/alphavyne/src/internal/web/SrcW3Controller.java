package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW3;
import com.alphaxine.alphavyne.src.internal.service.SrcW3Service;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W3 reads of Sourcing: the exact award optimiser and the bid history of a supplier. Read-only. */
@RestController
@RequestMapping("/api/src/w3")
public class SrcW3Controller {
    private final SrcW3Service svc;

    public SrcW3Controller(SrcW3Service svc) { this.svc = svc; }

    @GetMapping("/events/{number}/optimise-exact")
    @RequirePermission(SrcW3.P_OPTIMISE_EXACT)
    public Map<String, Object> optimise(@PathVariable("number") String number, @RequestParam(value = "maxShareBp", defaultValue = "10000") long maxShareBp, @RequestParam(value = "maxSuppliers", defaultValue = "0") long maxSuppliers) { return svc.optimiseExact(number, maxShareBp, maxSuppliers); }

    @GetMapping("/events/{number}/bid-history")
    @RequirePermission(SrcDocTypes.P_EVALUATE)
    public Map<String, Object> history(@PathVariable("number") String number, @RequestParam("vendor") String vendor) { return svc.bidHistory(number, vendor); }
}
