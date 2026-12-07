package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DemoData;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.masterdata.api.BusinessPartnerSearch;
import com.alphaxine.alphavyne.platform.masterdata.api.BusinessPartnerSummary;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * First start: loads the default chart of accounts and starter determination rules. With demo data enabled it also sets up Finance
 * for the demo company code 1000 (if the organisation module has it) and posts the demo journal. Runs after the platform demo loaders.
 */
@Component
public class StartupLoader implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(StartupLoader.class);
    static final String DEMO_COMPANY = "1000";

    private final LedgerService ledger;
    private final CompanyService companies;
    private final DeterminationService determination;
    private final LedgerStore store;
    private final OrgDirectory org;
    private final BusinessPartnerSearch partners;
    private final int initialFiscalYear;
    private final boolean demoData;

    public StartupLoader(LedgerService ledger, CompanyService companies, DeterminationService determination, LedgerStore store, OrgDirectory org,
                         BusinessPartnerSearch partners, @Value("${alphavyne.initial-fiscal-year}") int initialFiscalYear,
                         @Value("${alphavyne.demo-data}") boolean demoData) {
        this.ledger = ledger;
        this.companies = companies;
        this.determination = determination;
        this.store = store;
        this.org = org;
        this.partners = partners;
        this.initialFiscalYear = initialFiscalYear;
        this.demoData = demoData;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (ledger.bootstrapIfEmpty()) log.info("Loaded the default chart of accounts");
        int rules = determination.seedDefaultsIfEmpty("system");
        if (rules > 0) log.info("Loaded {} starter account-determination rules (demo mappings)", rules);
        if (!demoData || !org.companyCodeExists(DEMO_COMPANY)) return;

        if (companies.company(DEMO_COMPANY).isEmpty()) {
            companies.enable(new CompanyService.EnableRequest(DEMO_COMPANY, null, null, initialFiscalYear, null, null), "demo.seed");
            log.info("Set up Finance for demo company code {} (first fiscal year {})", DEMO_COMPANY, initialFiscalYear);
        }
        if (store.entries(DEMO_COMPANY).isEmpty()) {
            List<BusinessPartnerSummary> customers = partners.search("", "CUSTOMER", 1);
            List<BusinessPartnerSummary> vendors = partners.search("", "VENDOR", 1);
            if (customers.isEmpty() || vendors.isEmpty()) {
                log.warn("Demo journal not posted: the demo business partners (one customer, one vendor) are missing");
                return;
            }
            var entries = DemoData.entries(DEMO_COMPANY, customers.get(0).number(), vendors.get(0).number());
            entries.forEach(d -> ledger.postFromModule(d, "demo.seed"));
            log.info("Loaded {} demo journal entries", entries.size());
        }
    }
}
