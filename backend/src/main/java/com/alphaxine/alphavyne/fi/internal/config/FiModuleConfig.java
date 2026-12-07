package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FiModuleConfig {
    /** Launcher tile, shown to users who may view the chart of accounts (every Finance role). */
    @Bean
    public ModuleDescriptor financeModule() {
        return new ModuleDescriptor("fi", "Finance (FI)", "Multi-company general ledger, journal, AP/AR open items, year-end close, statements (Ind AS / US GAAP)",
                "/finance", FiPermissions.ACCOUNT_READ, 10);
    }
}
