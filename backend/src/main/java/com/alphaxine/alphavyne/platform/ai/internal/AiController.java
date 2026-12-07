package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.ai.api.AiPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    public record ChatRequest(String message) {}

    private final AiGateway gateway;

    public AiController(AiGateway gateway) { this.gateway = gateway; }

    @GetMapping("/tools")
    @RequirePermission(AiPermissions.COPILOT_USE)
    public List<AiGateway.ToolView> tools() { return gateway.toolViews(CurrentUser.require()); }

    @PostMapping("/chat")
    @RequirePermission(AiPermissions.COPILOT_USE)
    public AiGateway.ChatResult chat(@RequestBody ChatRequest r) { return gateway.chat(r.message(), CurrentUser.require()); }
}
