package com.alphaxine.alphavyne.platform.ai.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AiPermissions implements PermissionProvider {
    public static final String COPILOT_USE = "ai.copilot.use";
    public static final String SETTINGS_READ = "ai.settings.read";
    public static final String SETTINGS_UPDATE = "ai.settings.update";
    public static final String USAGE_READ = "ai.usage.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(COPILOT_USE, "Use the AI copilot (it can only use tools the user is permitted to use)"),
                new PermissionDef(SETTINGS_READ, "View AI provider settings, routing, redaction rules and budgets"),
                new PermissionDef(SETTINGS_UPDATE, "Enable AI providers and data classes, change routing, redaction rules and budgets"),
                new PermissionDef(USAGE_READ, "View the AI usage log"));
    }
}
