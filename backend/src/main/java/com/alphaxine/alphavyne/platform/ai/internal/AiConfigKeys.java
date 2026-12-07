package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AiConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec("ai.provider", ValueType.STRING, "AI provider id (stub = rule-based demo provider, no model)", "stub"),
                new ConfigKeySpec("ai.enabled_tools", ValueType.STRING_LIST, "Tool names the copilot may use; [\"*\"] = all registered tools", List.of("*")),
                new ConfigKeySpec("ai.rate_limit_per_minute", ValueType.NUMBER, "Maximum copilot requests per user per minute", 20L));
    }
}
