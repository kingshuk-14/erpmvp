package com.alphaxine.alphavyne.platform.masterdata.internal;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** DEMO data only: fictitious partners and materials. Names are invented. */
@Component
@Order(20)
public class MasterDataDemoData implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(MasterDataDemoData.class);
    private final MasterDataService service;
    private final MasterDataStore store;
    private final boolean demo;

    public MasterDataDemoData(MasterDataService service, MasterDataStore store, @Value("${alphavyne.demo-data:false}") boolean demo) {
        this.service = service;
        this.store = store;
        this.demo = demo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demo || !store.searchPartners(null, null, 1).isEmpty()) return;
        String a = "system.demo";
        service.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Acme Traders (demo)", null, "IN", "accounts@acme.example",
                null, "Kolkata", null, List.of("CUSTOMER"), null, null), a);
        service.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Globex Supplies (demo)", null, "IN", null,
                null, "Mumbai", null, List.of("VENDOR"), null, null), a);
        service.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Initech Services (demo)", null, "US", null,
                null, "Austin", null, List.of("CUSTOMER", "VENDOR"), null, null), a);
        service.createMaterial(new MasterDataService.MaterialRequest("Steel plate 10mm (demo)", "RAW", "KG", null, null), a);
        service.createMaterial(new MasterDataService.MaterialRequest("Consulting hour (demo)", "SERVICE", "HR", null, null), a);
        log.info("Loaded demo master data");
    }
}
