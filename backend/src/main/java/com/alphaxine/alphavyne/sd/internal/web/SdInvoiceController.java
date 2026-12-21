package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdPermissions;
import com.alphaxine.alphavyne.sd.internal.service.InvoicePdfService;
import java.util.Base64;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Invoice PDF download (WP-10). Same envelope as the offer letter: file name, content type and the bytes in base64. */
@RestController
@RequestMapping("/api/sd")
public class SdInvoiceController {
    private final InvoicePdfService pdf;
    private final DocEngine engine;

    public SdInvoiceController(InvoicePdfService pdf, DocEngine engine) {
        this.pdf = pdf;
        this.engine = engine;
    }

    @GetMapping("/billings/{number}/invoice.pdf")
    @RequirePermission(SdPermissions.BILLING_PRINT)
    public Map<String, Object> invoicePdf(@PathVariable("number") String number) {
        Doc b = engine.get("sd", SdDocTypes.BILLING, number, CurrentUser.require());
        byte[] bytes = pdf.render(b);
        return Data.mapOf("billing", number, "filename", "invoice-" + number + ".pdf", "contentType", "application/pdf", "layoutWarning", pdf.layoutWarning(b), "base64", Base64.getEncoder().encodeToString(bytes));
    }

    /** Whether the print button should be offered for a company code. */
    @GetMapping("/billings/{number}/invoice-status")
    @RequirePermission(SdPermissions.BILLING_PRINT)
    public Map<String, Object> invoiceStatus(@PathVariable("number") String number) {
        Doc b = engine.get("sd", SdDocTypes.BILLING, number, CurrentUser.require());
        return Data.mapOf("enabled", pdf.enabled(b.companyCode()), "posted", "POSTED".equals(b.status()), "layoutWarning", pdf.layoutWarning(b));
    }
}
