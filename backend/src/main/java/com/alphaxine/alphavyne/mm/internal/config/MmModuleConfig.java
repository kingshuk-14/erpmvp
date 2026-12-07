package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MmModuleConfig {
    @Bean
    public ModuleDescriptor materialsModule() {
        return new ModuleDescriptor("mm", "Materials (MM)", "Requisitions, purchase orders with approval, goods receipt, three-way-match invoice verification, stock and valuation, movements",
                "/mm", MmPermissions.MODULE_ACCESS, 20);
    }
}
