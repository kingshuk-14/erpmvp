package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.co.internal.service.CoPaService;
import com.alphaxine.alphavyne.co.internal.service.CoSettlementService;
import com.alphaxine.alphavyne.co.internal.service.CoW3Validators;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.internal.service.PsSettlementService;
import com.alphaxine.alphavyne.ps.internal.service.PsW3Hooks;
import com.alphaxine.alphavyne.ps.internal.service.PsW3Validators;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The in-memory ERP with the gap wave W3 Controlling and Project System services (worktree w61) registered. The posting events W3 needs are in the Finance migration fi V39 (moved there by the integrator); the in-memory determination store reads every fi migration, so nothing is registered here.
 */
public class CoPsW3Env extends FinCoW2Env {
    public CoPaService pa;
    public CoSettlementService coSettle;
    public PsSettlementService psSettle;
    public com.alphaxine.alphavyne.co.internal.service.CoIcService icService;
    public com.alphaxine.alphavyne.co.internal.service.CoOverheadService ohService;
    public com.alphaxine.alphavyne.ps.internal.service.PsOverheadService psOverhead;
    public com.alphaxine.alphavyne.co.internal.service.CoPayrollService payService;
    public com.alphaxine.alphavyne.co.internal.service.CoWipService wipService;
    public com.alphaxine.alphavyne.co.internal.service.CoPriceChangeService priceService;
    public com.alphaxine.alphavyne.co.internal.service.CoHierarchyCopyService hierCopy;
    public List<com.alphaxine.alphavyne.co.api.InventoryRevaluation> revaluers;
    public long stockQtyMilli = 0, stockUnitPrice = 0;
    public List<com.alphaxine.alphavyne.co.api.PayrollCostSource> payrollSources;
    public List<AssetCapitalisation> caps;
    public List<ProfitabilitySource.Fact> facts;

    public CoPsW3Env(Parts p) { super(p); }

    /** Maps the accounts of the W3 events to the demo chart (a customer does this in account determination). */
    public void mapW3Accounts() {
        String[][] r = {{"PS_SETTLEMENT_GL", "SETTLEMENT_RECEIVER", "551100"}, {"PS_SETTLEMENT_GL", "PROJECT_COST_CLEARING", "240100"}, {"CO_SETTLEMENT_GL", "SETTLEMENT_RECEIVER", "551100"}, {"CO_SETTLEMENT_GL", "ORDER_COST_CLEARING", "240100"},
                {"IC_RECHARGE_PROVIDER", "IC_RECEIVABLE", "150300"}, {"IC_RECHARGE_PROVIDER", "IC_RECHARGE_INCOME", "410100"}, {"IC_RECHARGE_RECEIVER", "IC_RECHARGE_EXPENSE", "551100"}, {"IC_RECHARGE_RECEIVER", "IC_PAYABLE", "240100"},
                {"CO_WIP_BUILD", "ORDER_WIP", "150300"}, {"CO_WIP_BUILD", "WIP_COST_RELIEF", "551100"}, {"CO_WIP_RELEASE", "WIP_COST_RELIEF", "551100"}, {"CO_WIP_RELEASE", "ORDER_WIP", "150300"}};
        for (String[] x : r) fiEnv.determination.createRule(new com.alphaxine.alphavyne.fi.internal.service.DeterminationService.RuleRequest(x[0], x[1], "*", "*", "*", "*", "*", x[2], "test"), "test");
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        facts = new ArrayList<>();
        ProfitabilitySource src = (company, from, to) -> facts.stream().filter(f -> (from == null || !f.date().isBefore(from)) && (to == null || !f.date().isAfter(to))).toList();
        pa = new CoPaService(p.records(), p.config(), List.of(src), p.numbering(), p.clock());
        coSettle = new CoSettlementService(p.records(), ((ErpEnv) this).costing, p.org(), pa);
        caps = new ArrayList<>(List.of(new AssetCapitalisation.FailClosed()));
        psSettle = new PsSettlementService(p.records(), p.config(), ((ErpEnv) this).costing, coSettle, p.posting(), caps, p.clock());
        ((ErpEnv) this).internalOrders.useLedger(new com.alphaxine.alphavyne.co.internal.service.OrderLedgerBridge(p.config(), p.posting(), caps));
        icService = new com.alphaxine.alphavyne.co.internal.service.CoIcService(p.records(), p.config(), ((ErpEnv) this).costing, p.posting(), p.org(), p.clock());
        ohService = new com.alphaxine.alphavyne.co.internal.service.CoOverheadService(p.records(), p.config(), ((ErpEnv) this).costing, p.org(), p.clock());
        psOverhead = new com.alphaxine.alphavyne.ps.internal.service.PsOverheadService(p.records(), ohService, ((ErpEnv) this).projects, p.numbering(), p.clock());
        payrollSources = new ArrayList<>();
        payService = new com.alphaxine.alphavyne.co.internal.service.CoPayrollService(p.records(), p.config(), ((ErpEnv) this).costing, p.org(), payrollSources, p.clock());
        payrollSources.add(new com.alphaxine.alphavyne.co.internal.service.CoNoPayrollCost());
        wipService = new com.alphaxine.alphavyne.co.internal.service.CoWipService(p.records(), p.config(), p.posting(), p.org(), p.clock());
        revaluers = new ArrayList<>(List.of(new com.alphaxine.alphavyne.co.api.InventoryRevaluation.FailClosed()));
        com.alphaxine.alphavyne.mm.api.StockApi fakeStock = (com.alphaxine.alphavyne.mm.api.StockApi) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {com.alphaxine.alphavyne.mm.api.StockApi.class},
                (proxy, method, args) -> method.getName().equals("available") ? (Object) stockQtyMilli : method.getName().equals("unitPrice") ? (Object) stockUnitPrice : method.getDeclaringClass() == Object.class ? null : (Object) 0L);
        priceService = new com.alphaxine.alphavyne.co.internal.service.CoPriceChangeService(p.records(), p.config(), fakeStock, p.org(), revaluers, p.clock());
        hierCopy = new com.alphaxine.alphavyne.co.internal.service.CoHierarchyCopyService(p.records(), ((ErpEnv) this).hierarchies, p.numbering(), p.clock());
        hooks.add(0, new CoW3Validators.PriceChangeHook(priceService));
        hooks.add(0, new CoW3Validators.WipRunHook(wipService));
        hooks.add(0, new CoW3Validators.PayrollTransferHook(payService));
        hooks.add(0, new CoW3Validators.OverheadRunHook(ohService));
        hooks.add(0, new PsW3Hooks.OverheadHook(psOverhead));
        hooks.add(0, new CoW3Validators.IcRechargeHook(icService));
        hooks.add(0, new PsW3Hooks.SettlementHook(psSettle));
        hooks.add(0, new CoW3Validators.PaLineHook());
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new CoW3Validators.PaCharacteristicValidator(p.records()));
        v.add(new CoW3Validators.PaValueFieldValidator(p.records()));
        v.add(new CoW3Validators.PaDerivationValidator(p.records()));
        v.add(new CoW3Validators.IcAgreementValidator(p.org()));
        v.add(new CoW3Validators.OverheadRuleValidator(p.records(), p.org()));
        v.add(new CoW3Validators.PayrollMapValidator());
        v.add(new PsW3Validators.SettlementProfileValidator());
        v.add(new PsW3Validators.SettlementRuleValidator(p.records(), coSettle));
        return v;
    }

    public static CoPsW3Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        CoPsW3Env e = new CoPsW3Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
