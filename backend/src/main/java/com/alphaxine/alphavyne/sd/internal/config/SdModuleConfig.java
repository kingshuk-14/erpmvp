package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.sd.api.SdPermissions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SdModuleConfig {
    @Bean
    public ModuleDescriptor salesModule() {
        return new ModuleDescriptor("sd", "Sales (SD)", "Pricing conditions, quotations, sales orders with credit and availability check, deliveries, billing, returns and credit memos", "/sd", SdPermissions.MODULE_ACCESS, 50);
    }
}
