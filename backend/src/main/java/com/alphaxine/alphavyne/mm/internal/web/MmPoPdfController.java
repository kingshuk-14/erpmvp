package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.service.PoPdfService;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Base64;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Purchase order PDF download, send and status (WP-09). Same envelope as the offer letter and the invoice: file name, content type and the bytes in base64. */
@RestController
@RequestMapping("/api/mm")
public class MmPoPdfController {
    private final PoPdfService pdf;
    private final DocEngine engine;

    public MmPoPdfController(PoPdfService pdf, DocEngine engine) {
        this.pdf = pdf;
        this.engine = engine;
    }

    @GetMapping("/orders/{number}/po.pdf")
    @RequirePermission(MmPermissions.PO_PRINT)
    public Map<String, Object> download(@PathVariable("number") String number) {
        Doc po = engine.get("mm", MmDocTypes.PO, number, CurrentUser.require());
        return Data.mapOf("po", number, "filename", "purchase-order-" + number + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(pdf.render(po)));
    }

    @GetMapping("/orders/{number}/po-status")
    @RequirePermission(MmPermissions.PO_PRINT)
    public Map<String, Object> status(@PathVariable("number") String number) { return pdf.status(engine.get("mm", MmDocTypes.PO, number, CurrentUser.require())); }

    @PostMapping("/orders/{number}/send")
    @RequirePermission(MmPermissions.PO_SEND)
    public PoPdfService.SendResult send(@PathVariable("number") String number) {
        Doc po = engine.get("mm", MmDocTypes.PO, number, CurrentUser.require());
        return pdf.send(po, CurrentUser.username());
    }

    @GetMapping("/order-changes/{number}/notice.pdf")
    @RequirePermission(MmPermissions.PO_PRINT)
    public Map<String, Object> changeNotice(@PathVariable("number") String number) {
        com.alphaxine.alphavyne.platform.security.Principal by = CurrentUser.require();
        com.alphaxine.alphavyne.platform.common.records.Doc c = engine.get("mm", com.alphaxine.alphavyne.mm.api.MmA1Types.POCHANGE, number, by);
        com.alphaxine.alphavyne.platform.common.records.Doc po = engine.get("mm", MmDocTypes.PO, Data.str(c.data(), "po"), by);
        return Data.mapOf("change", number, "filename", "po-change-" + number + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(pdf.changeNotice(c, po)));
    }
}
