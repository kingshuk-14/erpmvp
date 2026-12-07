package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class IamConfigKeys implements ConfigKeyProvider {
    public static final String SOD_ENFORCE = "iam.sod.enforce";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(SOD_ENFORCE, ConfigKeySpec.ValueType.BOOLEAN,
                "Reject role and user changes that give one person both sides of an active segregation-of-duties rule (ADMIN is exempt and reported separately). Off = report only.", false));
    }
}
