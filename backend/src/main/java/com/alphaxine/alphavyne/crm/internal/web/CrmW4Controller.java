package com.alphaxine.alphavyne.crm.internal.web;

import com.alphaxine.alphavyne.crm.api.CrmW4;
import com.alphaxine.alphavyne.crm.internal.service.CrmW4Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 CRM: satisfaction survey sending (CRM-040). */
@RestController
@RequestMapping("/api/crm/w4")
public class CrmW4Controller {
    private final CrmW4Service svc;

    public CrmW4Controller(CrmW4Service svc) { this.svc = svc; }

    @GetMapping("/surveys/pending")
    @RequirePermission(CrmW4.P_SURVEY_READ)
    public List<Map<String, Object>> pending() { return svc.pending(); }

    public record SendBody(String to) {}

    @PostMapping("/surveys/{ticket}/send")
    @RequirePermission(CrmW4.P_SURVEY_SEND)
    public Map<String, Object> send(@PathVariable("ticket") String ticket, @RequestBody SendBody b) { return svc.send(ticket, b == null ? null : b.to(), CurrentUser.require()); }
}
