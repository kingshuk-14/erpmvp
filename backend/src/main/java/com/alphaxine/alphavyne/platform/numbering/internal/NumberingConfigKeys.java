package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NumberingConfigKeys implements ConfigKeyProvider {
    public static final String WARN = "numbering.alerts.used_warn_percent", CRITICAL = "numbering.alerts.used_critical_percent";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(WARN, ValueType.NUMBER, "System page: an active number range that has used this percent of its numbers raises a WARNING (0 = never)", 80L),
                new ConfigKeySpec(CRITICAL, ValueType.NUMBER, "System page: an active number range that has used this percent of its numbers raises CRITICAL, because documents stop when it is exhausted (0 = never)", 95L));
    }
}
