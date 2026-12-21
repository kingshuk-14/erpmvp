package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Service;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Supplier-portal side of wave B2: questions and answers of an event (SRC-008) and the supplier's acceptance of the event's non-disclosure terms (SRC-053). */
@RestController
@RequestMapping("/api/src/portal/events")
public class SrcB2PortalController {
    private final PortalService portal;
    private final SrcB2Service b2;
    private final SrcKit kit;

    public SrcB2PortalController(PortalService portal, SrcB2Service b2, SrcKit kit) { this.portal = portal; this.b2 = b2; this.kit = kit; }

    public record QuestionBody(String question) {}
    public record AttestBody(String attestType, String text) {}

    private String vendorOf(Principal p, String event) {
        portal.eventDetail(p, event);   // refuses an event the supplier was not invited to
        return portal.who(p).vendor();
    }

    @GetMapping("/{number}/questions")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public List<Map<String, Object>> questions(@PathVariable("number") String number) { return b2.questionsFor(number, vendorOf(CurrentUser.require(), number)); }

    @PostMapping("/{number}/questions")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Doc ask(@PathVariable("number") String number, @RequestBody QuestionBody b) {
        Principal p = CurrentUser.require();
        return b2.askQuestion(number, vendorOf(p, number), b.question(), p.username());
    }

    @PostMapping("/{number}/attest")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Doc attest(@PathVariable("number") String number, @RequestBody AttestBody b) {
        Principal p = CurrentUser.require();
        String vendor = vendorOf(p, number);
        String type = b.attestType() == null ? "NDA" : b.attestType();
        if (!List.of("NDA", "CODE_OF_CONDUCT").contains(type)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("A supplier accepts NDA or CODE_OF_CONDUCT terms.");
        return kit.core().insert(SrcB2.ATTEST, "ACTIVE", null, vendor, null, 0, Data.mapOf("attestType", type, "vendor", vendor, "rfq", number, "text", b.text() == null ? "" : b.text(), "person", p.username(), "acceptedAt", kit.core().now().toString()), p.username());
    }
}
