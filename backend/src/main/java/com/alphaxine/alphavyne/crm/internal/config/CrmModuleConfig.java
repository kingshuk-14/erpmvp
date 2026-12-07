package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CrmModuleConfig {
    @Bean
    public ModuleDescriptor crmModule() {
        return new ModuleDescriptor("crm", "Customer Relationship (CRM)", "Leads with scoring, opportunities and pipeline forecast, contacts, activities, service tickets with SLA, campaigns, customer 360 and hand-off to Sales", "/crm", CrmPermissions.MODULE_ACCESS, 40);
    }
}
