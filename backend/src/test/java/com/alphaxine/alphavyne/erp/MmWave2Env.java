package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.CatalogueFlows;
import com.alphaxine.alphavyne.mm.internal.service.ClassificationService;
import com.alphaxine.alphavyne.mm.internal.service.MmMaterialsHooks;
import com.alphaxine.alphavyne.mm.internal.service.StubPunchOutProvider;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import java.util.List;

/** ErpEnv plus the wave-2 materials services (classification, e-catalogue, punch-out; subcontracting, vendor evaluation, landed cost, forecasting), kept in one subclass so the shared ErpEnv stays untouched by this branch. */
public class MmWave2Env extends ErpEnv {
    public ClassificationService classification;
    public CatalogueFlows catalogue;
    public com.alphaxine.alphavyne.mm.internal.service.TradeService trade;
    public com.alphaxine.alphavyne.mm.internal.service.ForecastService forecast;
    public com.alphaxine.alphavyne.mm.internal.service.SupplierRiskService supplierRisk;
    public com.alphaxine.alphavyne.mm.internal.service.SubcontractService subcontract;
    public com.alphaxine.alphavyne.mm.internal.service.VendorEvaluationService vendorEval;
    public com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows vendorSourcing;

    public MmWave2Env(Parts p) {
        super(p);
        catalogue = new CatalogueFlows(engine, p.records(), p.md(), p.config(), p.clock(), List.of(new StubPunchOutProvider()));
        subcontract = new com.alphaxine.alphavyne.mm.internal.service.SubcontractService(p.records(), stock, p.posting(), purchaseRules, engine, p.config(), p.clock());
        forecast = new com.alphaxine.alphavyne.mm.internal.service.ForecastService(stock, p.config(), p.clock(), List.of(new com.alphaxine.alphavyne.mm.internal.service.StubDemandForecast()));
        supplierRisk = new com.alphaxine.alphavyne.mm.internal.service.SupplierRiskService(new com.alphaxine.alphavyne.src.internal.service.SupplierStandingService(srcKit.core(), srcKit.performance()), new com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService(p.records()), p.config(), List.of(new com.alphaxine.alphavyne.mm.internal.service.StubExternalRisk(p.records())));
        vendorSourcing = new com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows(engine, new com.alphaxine.alphavyne.src.internal.service.SupplierStandingService(srcKit.core(), srcKit.performance()), vendorEval, p.config(), p.clock());
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys().keys()) if (k.defaultValue() != null) p.config().values.putIfAbsent(k.key(), k.defaultValue());
        for (var k : new MmMaterialsConfigKeys().keys()) p.config().values.put(k.key(), k.defaultValue());
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        classification = new ClassificationService(p.records(), p.config());
        vendorEval = new com.alphaxine.alphavyne.mm.internal.service.VendorEvaluationService(new com.alphaxine.alphavyne.src.internal.service.SupplierStandingService(srcKit.core(), srcKit.performance()), new com.alphaxine.alphavyne.qm.internal.service.QualityFactsService(p.records(), p.config()), p.config());
        hooks.removeIf(h -> h instanceof com.alphaxine.alphavyne.mm.internal.service.MmHooks.PoHook);
        hooks.add(new com.alphaxine.alphavyne.mm.internal.service.MmHooks.PoHook(purchaseRules, List.of(vendorEval)));
        hooks.add(new MmMaterialsHooks.ClassifyHook(classification));
        trade = new com.alphaxine.alphavyne.mm.internal.service.TradeService(p.records(), p.config());
        hooks.add(new MmMaterialsHooks.ShipmentHook(trade)); hooks.add(new MmMaterialsHooks.LandedHook(trade));
        hooks.add(new MmMaterialsHooks.CatalogHook());
        hooks.add(new MmMaterialsHooks.SubconHook(new com.alphaxine.alphavyne.mm.internal.service.SubconRules()));
        hooks.add(new MmMaterialsHooks.PunchOutHook());
    }

    public static MmWave2Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        MmWave2Env e = new MmWave2Env(ErpEnv.inMemoryParts(fi));
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        return e;
    }
}
