package com.alphaxine.alphavyne.src.internal.config;

import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SrcModuleConfig {
    @Bean
    public ModuleDescriptor sourcingModule() {
        return new ModuleDescriptor("src", "Sourcing (SRC)", "Supplier registration, RFQ with invited bids, weighted comparison, award with approval, contracts",
                "/src", SrcPermissions.MODULE_ACCESS, 40);
    }

    @Bean
    public ModuleDescriptor supplierPortalModule() {
        return new ModuleDescriptor("src-portal", "Supplier portal", "For external suppliers: invited events, auctions, orders, shipping notices, invoices and your scorecard",
                "/supplier-portal", SrcPermissions.PORTAL_ACCESS, 41);
    }
}
