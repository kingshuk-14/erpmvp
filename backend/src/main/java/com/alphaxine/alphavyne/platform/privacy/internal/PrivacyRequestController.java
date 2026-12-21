package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.privacy.api.PrivacyPermissions;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Data subject requests: the overdue list and counts (PLATFORM-123). The requests themselves are documents (privacy.PRIVACYREQ) handled through the generic document API. */
@RestController
@RequestMapping("/api/privacy/requests")
public class PrivacyRequestController {
    private final PrivacyHooks.Requests requests;

    public PrivacyRequestController(PrivacyHooks.Requests requests) { this.requests = requests; }

    @GetMapping("/overdue")
    @RequirePermission(PrivacyPermissions.REQUEST_REPORT)
    public Map<String, Object> overdue() { return requests.overdue(); }
}
