package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Payment proposal review (FI-002): what posting a proposed run would pay and clear, and whether it would still be accepted. Read-only; the engine applies company scope. */
@RestController
@RequestMapping("/api/finance/payment-runs")
public class FiPaymentReviewController {
    private final DocEngine engine;
    private final PaymentRunService runs;

    public FiPaymentReviewController(DocEngine engine, PaymentRunService runs) { this.engine = engine; this.runs = runs; }

    @GetMapping("/{number}/review")
    @RequirePermission("fi.payrun.read")
    public Map<String, Object> review(@PathVariable("number") String number) {
        Doc run = engine.get("fi", FiDocTypes.PAYRUN, number, CurrentUser.require());
        return runs.review(run);
    }
}
