package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.crm.internal.service.CrmExtHooks;
import com.alphaxine.alphavyne.crm.internal.service.CustomerCasesService;
import com.alphaxine.alphavyne.sd.internal.service.ContractService;
import com.alphaxine.alphavyne.sd.internal.service.CustomerPortalAccounts;
import com.alphaxine.alphavyne.sd.internal.service.CustomerPortalService;
import com.alphaxine.alphavyne.sd.internal.service.SdExtHooks;
import java.util.List;

/** The in-memory ERP with the later sales and finance-extension hooks (wave 2 sales/fin-ext) registered. Hooks are added in {@link #extendHooks}, which runs inside the parent's constructor. */
public class SalesExtEnv extends ErpEnv {
    public ContractService contracts;
    public com.alphaxine.alphavyne.mm.internal.service.ScheduleRules scheduleRules;
    public com.alphaxine.alphavyne.mm.internal.service.ScheduleFlows scheduleFlows;
    public com.alphaxine.alphavyne.mm.internal.service.ContractConsumption contractConsumption;
    public com.alphaxine.alphavyne.crm.internal.service.AccountLinkRules accountLinks;
    public com.alphaxine.alphavyne.crm.internal.service.CrmAccountService crmAccounts;
    public com.alphaxine.alphavyne.crm.internal.service.CampaignAttribution attribution;
    public com.alphaxine.alphavyne.sd.internal.service.RecurringBillingService recurring;
    public CustomerPortalAccounts custAccounts;
    public com.alphaxine.alphavyne.sd.internal.service.PortalAccess portalAccess;
    public CustomerPortalService portal;
    /** The in-memory Finance behind this environment (set by {@link #inMemory}); WP-14 tests read the ledger through it. */
    public com.alphaxine.alphavyne.fi.FiEnv fiEnv;
    public CustomerCasesService cases;
    public com.alphaxine.alphavyne.sd.internal.service.QuoteCostingService costing;

    public SalesExtEnv(Parts p) {
        super(p);
        init(p);
    }

    /** With a TDS counter store of the caller's choice (the pilot scenarios pass the real JDBC one). */
    public SalesExtEnv(Parts p, com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore positions) {
        super(p, positions);
        init(p);
    }

    private void init(Parts p) {
        costing = new com.alphaxine.alphavyne.sd.internal.service.QuoteCostingService(p.records(), p.config(), List.of(new com.alphaxine.alphavyne.sd.internal.service.StatisticalCosting()), costRates, p.clock());
        crmAccounts = new com.alphaxine.alphavyne.crm.internal.service.CrmAccountService(engine, accountLinks, p.config(), receivables, p.clock());
        attribution = new com.alphaxine.alphavyne.crm.internal.service.CampaignAttribution(engine);
        scheduleFlows = new com.alphaxine.alphavyne.mm.internal.service.ScheduleFlows(engine, sourcing, p.clock());
        contractConsumption = new com.alphaxine.alphavyne.mm.internal.service.ContractConsumption(p.records(), sourcing, p.clock());
        cases = new CustomerCasesService(engine, p.records(), p.numbering(), p.audit(), p.clock());
        portal = new CustomerPortalService(p.records(), custAccounts, billing, receivables, p.org(), List.of(cases), portalAccess, logins, p.audit());
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        contracts = new ContractService(p.records(), p.config(), p.clock());
        hooks.add(new SdExtHooks.ContractHook(contracts));
        recurring = new com.alphaxine.alphavyne.sd.internal.service.RecurringBillingService(projectBilling, p.clock());
        hooks.add(new SdExtHooks.SubscriptionHook(recurring));
        portalAccess = new com.alphaxine.alphavyne.sd.internal.service.PortalAccess(p.config(), p.clock());
        custAccounts = new CustomerPortalAccounts(p.records(), logins, p.audit(), portalAccess);
        hooks.add(new SdExtHooks.CustomerAccountHook(custAccounts));
        hooks.add(new CrmExtHooks.TicketMessageHook(p.records()));
        accountLinks = new com.alphaxine.alphavyne.crm.internal.service.AccountLinkRules(p.records());
        hooks.add(new CrmExtHooks.AccountLinkHook(accountLinks));
        hooks.add(new CrmExtHooks.TouchHook());
        scheduleRules = new com.alphaxine.alphavyne.mm.internal.service.ScheduleRules(p.records(), sourcing, p.clock());
        hooks.add(scheduleRules);
        var mh = (com.alphaxine.alphavyne.mm.internal.service.MmHooks.MoveHook) hooks.stream().filter(h -> h instanceof com.alphaxine.alphavyne.mm.internal.service.MmHooks.MoveHook).findFirst().orElseThrow();
        hooks.remove(mh);
        hooks.add(new com.alphaxine.alphavyne.mm.internal.service.MmHooks.MoveHook(mh.service().withBookings(List.of(new com.alphaxine.alphavyne.co.internal.service.CostCentreBooking(((ErpEnv) this).costing), new com.alphaxine.alphavyne.ps.internal.service.ProjectCostBooking(p.records(), p.numbering(), projects), new com.alphaxine.alphavyne.pp.internal.service.ProductionOrderBooking(p.records()), new com.alphaxine.alphavyne.pm.internal.service.MaintenanceOrderBooking(p.records(), ((ErpEnv) this).costing)))));
    }

    public static SalesExtEnv inMemory() {
        com.alphaxine.alphavyne.fi.FiEnv fi = new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026);
        SalesExtEnv e = new SalesExtEnv(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        return e;
    }
}
