package com.alphaxine.alphavyne.plm.internal.config;

import com.alphaxine.alphavyne.plm.api.PlmPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PlmModuleConfig {
    @Bean
    public ModuleDescriptor plmModuleTile() {
        return new ModuleDescriptor("plm", "Product Lifecycle (PLM)", "Bills of material and routings with versions, engineering changes with impact analysis, where-used", "/plm", PlmPermissions.MODULE_ACCESS, 120);
    }
}
