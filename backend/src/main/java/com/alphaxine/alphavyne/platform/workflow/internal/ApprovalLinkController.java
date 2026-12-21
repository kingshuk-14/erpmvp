package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Approval by link (PLATFORM-052). Every call needs a signed-in approver. */
@RestController
@RequestMapping("/api/workflow/approval-links")
public class ApprovalLinkController {
    public record Make(String request) {}
    public record Decide(boolean approve, String comment) {}

    private final ApprovalLinkService links;

    public ApprovalLinkController(ApprovalLinkService links) { this.links = links; }

    @PostMapping("")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public Map<String, Object> create(@RequestBody Make b) { return links.create(b.request(), CurrentUser.require()); }

    @GetMapping("/{token}")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public Doc open(@PathVariable("token") String token) { return links.open(token, CurrentUser.require()); }

    @PostMapping("/{token}/decision")
    @RequirePermission(WorkflowPermissions.INBOX_READ)
    public Doc decide(@PathVariable("token") String token, @RequestBody Decide b) { return links.decide(token, b.approve(), b.comment(), CurrentUser.require()); }
}
