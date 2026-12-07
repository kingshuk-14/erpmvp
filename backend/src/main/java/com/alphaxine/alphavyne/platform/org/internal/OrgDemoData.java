package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** DEMO data only (alphavyne.demo-data=true): a fictitious company structure so the console is not empty. */
@Component
@Order(20)
public class OrgDemoData implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(OrgDemoData.class);
    private final OrgService service;
    private final OrgStore store;
    private final boolean demo;

    public OrgDemoData(OrgService service, OrgStore store, @Value("${alphavyne.demo-data:false}") boolean demo) {
        this.service = service;
        this.store = store;
        this.demo = demo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demo || !store.list(OrgUnitType.COMPANY_CODE).isEmpty()) return;
        Principal sys = new Principal("system", "system.demo", "Demo seed", Set.of(),
                Map.of(Principal.SCOPE_COMPANY_CODE, Set.of("*"), Principal.SCOPE_PLANT, Set.of("*")));
        service.create(new OrgService.UnitRequest("COMPANY_CODE", "1000", "Demo Company India Pvt Ltd (demo)", null, "IN", "INR", true), sys);
        service.create(new OrgService.UnitRequest("PLANT", "1010", "Demo Plant Kolkata (demo)", "1000", "IN", null, true), sys);
        service.create(new OrgService.UnitRequest("STORAGE_LOCATION", "0001", "Main store (demo)", "1010", null, null, true), sys);
        service.create(new OrgService.UnitRequest("COST_CENTRE", "CC1000", "Administration (demo)", "1000", null, null, true), sys);
        service.create(new OrgService.UnitRequest("PROFIT_CENTRE", "PC1000", "Services (demo)", "1000", null, null, true), sys);
        log.info("Loaded demo organisation structure");
    }
}
