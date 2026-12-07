package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.sd.api.SdExt;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SdExtModuleConfig {
    @Bean
    public ModuleDescriptor customerPortalModule() {
        return new ModuleDescriptor("sd-portal", "Customer portal", "For external customers: your orders and delivery tracking, invoices and account status, and service tickets",
                "/customer-portal", SdExt.PORTAL_ACCESS, 51);
    }
}
