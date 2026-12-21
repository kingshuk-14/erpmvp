package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NotifyConfigKeys implements ConfigKeyProvider {
    public static final String ENABLED = "notify.enabled", EMAIL = "notify.email.enabled", LANGUAGE = "notify.default_language";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Notification framework master switch. Off: events create no notifications and every module behaves as before", false),
                new ConfigKeySpec(EMAIL, ValueType.BOOLEAN, "Also e-mail notifications whose rule channel is EMAIL or BOTH, through the mail channel (kind HR_NOTICE or ALERT, internal recipients only, mail.enabled must be on). Off: in-app only", false),
                new ConfigKeySpec(LANGUAGE, ValueType.STRING, "Language code of the template used when the recipient has no preferred language or the template family has none in it", "en"));
    }
}
