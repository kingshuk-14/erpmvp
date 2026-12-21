package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.internal.service.SdA1Service;
import com.alphaxine.alphavyne.sd.internal.service.SdOutputService;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 endpoints of Sales: output of documents (SD-071) and the reasons a document needs approval (SD-030). */
@RestController
@RequestMapping("/api/sd")
public class SdA1Controller {
    private final SdOutputService output;
    private final SdA1Service a1;
    private final DocEngine engine;

    public SdA1Controller(SdOutputService output, SdA1Service a1, DocEngine engine) { this.output = output; this.a1 = a1; this.engine = engine; }

    @GetMapping("/output/{kind}/{number}")
    @RequirePermission(SdA1Types.P_OUTPUT_READ)
    public Map<String, Object> status(@PathVariable("kind") String kind, @PathVariable("number") String number) { return output.status(kind, number, CurrentUser.require()); }

    @GetMapping("/output/{kind}/{number}/pdf")
    @RequirePermission(SdA1Types.P_OUTPUT_PRINT)
    public Map<String, Object> pdf(@PathVariable("kind") String kind, @PathVariable("number") String number) {
        byte[] bytes = output.render(kind, number, CurrentUser.require());
        return Data.mapOf("number", number, "filename", kind.toLowerCase().replace('_', '-') + "-" + number + ".pdf", "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(bytes));
    }

    public record SendBody(String to) {}

    @PostMapping("/output/{kind}/{number}/send")
    @RequirePermission(SdA1Types.P_OUTPUT_SEND)
    public Map<String, Object> send(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody SendBody b) {
        SdOutputService.SendResult r = output.send(kind, number, b == null ? null : b.to(), CurrentUser.require());
        return Data.mapOf("sent", r.sent(), "detail", r.detail(), "to", r.to());
    }

    @GetMapping("/approval-check/{kind}/{number}")
    @RequirePermission(SdA1Types.P_APPROVAL_READ)
    public Map<String, Object> approvalCheck(@PathVariable("kind") String kind, @PathVariable("number") String number) {
        Doc d = engine.get("sd", kind, number, CurrentUser.require());
        String action = "ORDER".equals(kind) ? "confirm" : "send";
        List<String> reasons = a1.approvalReasons(kind, action, d);
        return Data.mapOf("number", number, "action", action, "needsApproval", !reasons.isEmpty(), "reasons", reasons);
    }
}
