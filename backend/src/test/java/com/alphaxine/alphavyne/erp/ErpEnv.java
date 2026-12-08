package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiAssetPermissions;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.internal.service.CashApplicationService;
import com.alphaxine.alphavyne.fi.internal.service.CustomerStatementService;
import com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService;
import com.alphaxine.alphavyne.fi.internal.service.FiBankHook;
import com.alphaxine.alphavyne.fi.internal.service.FiVendorStatementHook;
import com.alphaxine.alphavyne.fi.internal.service.VendorStatementService;
import com.alphaxine.alphavyne.fi.internal.service.FiArHooks;
import com.alphaxine.alphavyne.fi.internal.service.FiPayRunHook;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.fi.internal.service.ReceivablesService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MovementService;
import com.alphaxine.alphavyne.mm.internal.service.PurchaseRules;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.mm.internal.service.ReceivingService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.api.PpPermissions;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import com.alphaxine.alphavyne.pp.internal.service.MrpService;
import com.alphaxine.alphavyne.pp.internal.service.PpHooks;
import com.alphaxine.alphavyne.pp.internal.service.ProductionService;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.hcm.internal.service.*;
import com.alphaxine.alphavyne.hcm.internal.service.PeopleService;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.api.PmPermissions;
import com.alphaxine.alphavyne.pm.internal.service.MaintenanceService;
import com.alphaxine.alphavyne.pm.internal.service.PmFlows;
import com.alphaxine.alphavyne.pm.internal.service.PmHooks;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsPermissions;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.ps.internal.service.ProjectService;
import com.alphaxine.alphavyne.ps.internal.service.PsHooks;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.api.QmPermissions;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import com.alphaxine.alphavyne.qm.internal.service.QmFlows;
import com.alphaxine.alphavyne.qm.internal.service.QmHooks;
import com.alphaxine.alphavyne.qm.internal.service.QualityService;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.co.internal.service.CoHooks;
import com.alphaxine.alphavyne.co.internal.service.CostingService;
import com.alphaxine.alphavyne.plm.api.PlmPermissions;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import com.alphaxine.alphavyne.plm.internal.service.PlmFlows;
import com.alphaxine.alphavyne.plm.internal.service.PlmHooks;
import com.alphaxine.alphavyne.plm.internal.service.PlmService;
import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.crm.internal.config.CrmConfigKeys;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.crm.internal.service.CrmHooks;
import com.alphaxine.alphavyne.crm.internal.service.CrmRules;
import com.alphaxine.alphavyne.sd.api.SdPermissions;
import com.alphaxine.alphavyne.sd.internal.config.SdConfigKeys;
import com.alphaxine.alphavyne.sd.internal.service.BillingService;
import com.alphaxine.alphavyne.sd.internal.service.DeliveryService;
import com.alphaxine.alphavyne.sd.internal.service.PricingService;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService;
import com.alphaxine.alphavyne.sd.internal.service.SdFlows;
import com.alphaxine.alphavyne.sd.internal.service.SdHooks;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.src.internal.service.SrcHooks;
import com.alphaxine.alphavyne.src.internal.service.SrcCore;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import com.alphaxine.alphavyne.p2p.FakeLogins;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.qm.internal.service.QualityFactsService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import com.alphaxine.alphavyne.wm.internal.service.WmHooks;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every built business module wired over a given infrastructure (records, numbering, posting, links, master data...): the in-memory one for unit scenario tests and a
 * PostgreSQL-backed one for the database scenario tests. No Spring.
 */
public class ErpEnv {
    /** The infrastructure the business modules sit on. */
    public record Parts(Clock clock, AuditLog audit, RecordStores records, NumberingService numbering, DocumentLinks links, MasterDataService md, OrgDirectory org, PostingApi posting,
                        SubledgerService subledger, P2pEnv.FakeConfig config) {}

    public final Parts p;
    public final WorkflowService workflow;
    public final DocEngineImpl engine;
    public final ReferenceService refs;
    public final ApprovalDecisionService decisions;
    public final SourcingService sourcing;
    public final SrcKit srcKit;
    public final FakeLogins logins = new FakeLogins();
    public final WarehouseService warehouse;
    public final StockService stock;
    public final com.alphaxine.alphavyne.mm.internal.service.ReservationService reservationService;
    public final PurchaseRules purchaseRules;
    public final ReceivingService receiving;
    public final InvoiceService invoices;
    public final PurchasingFlows purchasingFlows;
    public final PricingService pricing;
    public final SalesOrderService salesOrders;
    public final DeliveryService deliveries;
    public final BillingService billing;
    public final SdFlows sdFlows;
    public final CashApplicationService cash;
    public final com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore tdsPositions;
    public final com.alphaxine.alphavyne.fi.internal.service.TdsService tdsService;
    public final com.alphaxine.alphavyne.fi.internal.service.TdsReceivableService tdsReceivable;
    public final com.alphaxine.alphavyne.fi.internal.service.TdsWriteoffService tdsWriteoff;
    public final com.alphaxine.alphavyne.fi.internal.service.TdsPayableService tdsPayable;
    public final PaymentRunService payruns;
    /** The invoice tax splits Finance can find (Sales publishes its billing documents; a test may add a fake). */
    public final List<com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit> taxSplits = new ArrayList<>();
    public final CustomerStatementService statements;
    public final BankReconciliationService bank;
    public final VendorStatementService vendorStatements;
    public final CrmRules crmRules;
    public final PlmService plm;
    public final com.alphaxine.alphavyne.plm.internal.service.PlmDepth plmDepth;
    public final com.alphaxine.alphavyne.pp.internal.service.SchedulingService scheduling;
    public final CostingService costing;
    public final com.alphaxine.alphavyne.co.internal.service.InternalOrderService internalOrders;
    public final com.alphaxine.alphavyne.co.internal.service.PlanningService planning;
    public final QualityService quality;
    public final com.alphaxine.alphavyne.mm.internal.service.QualityReceipt qualityReceipt;
    public final com.alphaxine.alphavyne.qm.internal.service.CertificateService certificates;
    public final com.alphaxine.alphavyne.qm.internal.service.SpcService spc;
    public final com.alphaxine.alphavyne.qm.internal.service.SupplierQualityService supplierQuality;
    public final com.alphaxine.alphavyne.qm.internal.service.AuditExportService auditExport;
    public final com.alphaxine.alphavyne.pm.internal.service.InstrumentRegisterService instruments;
    public final com.alphaxine.alphavyne.qm.internal.service.CalibrationService calibration;
    public final com.alphaxine.alphavyne.pm.internal.service.ComplianceService compliance;
    public final com.alphaxine.alphavyne.pm.internal.service.ReliabilityService reliability;
    public final com.alphaxine.alphavyne.pm.internal.service.PredictiveService predictive;
    public final com.alphaxine.alphavyne.pm.internal.service.DigitalTwinService twins;
    public com.alphaxine.alphavyne.pm.internal.service.SparesService spares;
    public com.alphaxine.alphavyne.qm.internal.service.CapaService capa;
    public com.alphaxine.alphavyne.ps.internal.service.TemplateService templates;
    public final com.alphaxine.alphavyne.qm.internal.service.WarrantyService warranty;
    public final com.alphaxine.alphavyne.qm.internal.service.VisionService vision;
    public QmFlows qmFlows;
    public final ProductionService production;
    public MrpService mrp;
    public com.alphaxine.alphavyne.pp.internal.service.ReworkService rework;
    public com.alphaxine.alphavyne.pp.internal.service.AlertService alerts;
    public com.alphaxine.alphavyne.pp.internal.service.AlertNotifier alertNotifier;
    public com.alphaxine.alphavyne.platform.events.internal.OutboxService outboxService;
    public com.alphaxine.alphavyne.pp.internal.service.OeeService oee;
    public final MaintenanceService maintenance;
    public PmFlows pmFlows;
    /** Production lookups the vision service validates order and operation against; empty until a test adds one (the PO-1 style references of older tests stay valid). */
    /** Delivery lookups warranty claims are verified against; empty until a test adds one. */
    public final List<com.alphaxine.alphavyne.qm.api.DeliveryLookup> deliveryLookups = new java.util.ArrayList<>();
    public final List<com.alphaxine.alphavyne.qm.api.ProductionOperationLookup> visionLookups = new java.util.ArrayList<>();
    public final com.alphaxine.alphavyne.pm.internal.service.FunctionalLocationService funcLocs;
    public final com.alphaxine.alphavyne.pm.internal.service.SensorRollupService sensorRollup;
    public final ProjectService projects;
    public final com.alphaxine.alphavyne.mm.internal.service.ServiceAccrual serviceAccrual;
    public final com.alphaxine.alphavyne.mm.internal.service.GrIrReport grir;
    public final List<com.alphaxine.alphavyne.mm.api.CostObjectBooking> serviceBookings = new ArrayList<>();
    public final com.alphaxine.alphavyne.co.internal.service.ActivityCostingService abc;
    public final com.alphaxine.alphavyne.co.internal.service.HierarchyService hierarchies;
    public final com.alphaxine.alphavyne.ps.internal.service.EvmService evm;
    public final com.alphaxine.alphavyne.ps.internal.service.StageGateService gates;
    public final com.alphaxine.alphavyne.ps.internal.service.PortfolioService portfolio;
    public final com.alphaxine.alphavyne.ps.internal.service.BillingPlanService billingPlans;
    public final com.alphaxine.alphavyne.ps.internal.service.ChangeOrderService changeOrders;
    public final com.alphaxine.alphavyne.ps.internal.service.NetworkService networks;
    public final com.alphaxine.alphavyne.ps.internal.service.ResourceService resources;
    public final com.alphaxine.alphavyne.sd.internal.service.ProjectBillingService projectBilling;
    public final PeopleService people;
    public final HcmCore hcmCore;
    public final RulesService hcmRules;
    public final OnboardingService onboarding;
    public final RewardsService rewards;
    public final RecruitingService recruiting;
    public final PerformanceService performance;
    public final TalentService talent;
    public final LearningService learning;
    public final WorkforceService workforce;
    public final NurtureService nurture;
    public final ClockService punchClock;
    public final LabourHoursService labour;
    public final com.alphaxine.alphavyne.co.internal.service.CostRateService costRates;
    public final com.alphaxine.alphavyne.ps.internal.service.LabourCostService labourCost;
    public final com.alphaxine.alphavyne.ps.internal.service.WipService wip;
    public final com.alphaxine.alphavyne.co.internal.service.ProfitabilityService profitability;
    public final PayrollService payroll;
    public final PostingApi posting;
    public final SelfService self;
    public final ScopeService scope;
    public PlmFlows plmFlows;
    public com.alphaxine.alphavyne.plm.internal.service.PlmDesignRules plmRules;
    public com.alphaxine.alphavyne.plm.internal.service.PlmDesignService plmDesign;
    public com.alphaxine.alphavyne.plm.internal.service.PlmTraceFlows plmTrace;
    public CrmFlows crm;
    public com.alphaxine.alphavyne.crm.internal.service.ForecastService crmForecast;
    public final ReceivablesService receivables;
    public com.alphaxine.alphavyne.fi.internal.service.TaxService taxService;
    public com.alphaxine.alphavyne.fi.internal.service.TaxInboundService taxInbound;
    public com.alphaxine.alphavyne.fi.internal.service.TaxProviderService taxProviders;
    public final List<DocTypeProvider> types;
    public final Principal user, approver;
    /** Account balance (debit minus credit, company 1000, IND_AS) from whichever ledger this environment runs on. */
    /** Number, hash and amounts of every entry of company 1000, in chain order (in-memory environments): two runs that did the same thing have the same list. */
    public java.util.function.Supplier<List<String>> ledgerChain = () -> { throw new IllegalStateException("no ledger chain probe set"); };
    /** Head of the company 1000 hash chain (last sequence and last hash) as one string, to assert that a read-only or flag-off path leaves the ledger byte-identical. */
    public java.util.function.Supplier<String> ledgerHead = () -> { throw new IllegalStateException("no ledger probe set"); };
    public java.util.function.ToLongFunction<String> ledgerBalance = a -> { throw new IllegalStateException("no ledger probe set"); };

    public ErpEnv(Parts p) { this(p, new com.alphaxine.alphavyne.fi.InMemoryTdsPositionStore()); }

    /** @param tdsPositions the threshold counter store: in memory for unit scenarios, the JDBC one on PostgreSQL */
    public ErpEnv(Parts p, com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore tdsPositions) {
        this.p = p;
        this.tdsPositions = tdsPositions;
        types = List.of(new FiDocTypes(), new MmDocTypes(), new com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes(), new com.alphaxine.alphavyne.mm.api.MmAwardTypes(), new WmDocTypes(), new SrcDocTypes(), new SdDocTypes(), new CrmDocTypes(), new PlmDocTypes(), new CoDocTypes(), new QmDocTypes(), new PpDocTypes(), new PmDocTypes(), new PsDocTypes(), new HcmDocTypes());
        List<PermissionProvider> perms = List.of(new FiPermissions(), new FiAssetPermissions(), new MmPermissions(), new com.alphaxine.alphavyne.mm.api.MmMaterialsPermissions(), new com.alphaxine.alphavyne.mm.api.MmAwardPermissions(), new WmPermissions(), new SrcPermissions(), new SdPermissions(), new CrmPermissions(), new PlmPermissions(), new CoPermissions(), new QmPermissions(), new PpPermissions(), new PmPermissions(), new PsPermissions(), new HcmPermissions(), new WorkflowPermissions(), new RecordPermissions());
        Set<String> all = new LinkedHashSet<>();
        perms.forEach(x -> x.permissions().forEach(d -> all.add(d.code())));
        user = new Principal("u-user", "sales.user", "Sales user", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        approver = new Principal("u-approver", "approver", "Approver", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        RecordStores records = p.records();
        List<com.alphaxine.alphavyne.platform.events.api.EventSubscriber> subs = new ArrayList<>();
        OutboxService outbox = new OutboxService(records, subs, p.clock());
        this.outboxService = outbox;
        workflow = new WorkflowService(records, p.numbering(), p.audit(), p.clock(), perms);
        sourcing = new SourcingService(records, p.numbering(), p.links(), p.md(), p.md(), p.config(), p.audit(), p.clock());
        warehouse = new WarehouseService(records, p.numbering(), p.audit(), p.clock());
        stock = new StockService(records, p.numbering(), p.config(), p.audit(), warehouse, p.clock());
        srcKit = SrcKit.build(new SrcCore(records, p.numbering(), p.config(), p.audit(), p.links(), p.md(), p.clock()), new ProcurementFactsService(records), new QualityFactsService(records, p.config()), logins);
        List<com.alphaxine.alphavyne.mm.api.CostObjectCheck> costChecks = List.of(new com.alphaxine.alphavyne.ps.internal.service.ProjectCostObject(records), new com.alphaxine.alphavyne.pp.internal.service.ProductionOrderCostObject(records), new com.alphaxine.alphavyne.pm.internal.service.MaintenanceOrderCostObject(records));
        serviceAccrual = new com.alphaxine.alphavyne.mm.internal.service.ServiceAccrual(p.config(), p.org(), costChecks, serviceBookings, p.posting());
        purchaseRules = new PurchaseRules(records, p.org(), sourcing, p.audit(), p.clock(), serviceAccrual);
        qualityReceipt = new com.alphaxine.alphavyne.mm.internal.service.QualityReceipt(records, stock, p.config(), p.clock());
        quality = new QualityService(records, p.numbering(), p.config(), p.clock(), p.audit(), List.of(qualityReceipt));
        receiving = new ReceivingService(records, p.posting(), p.links(), stock, purchaseRules, p.config(), quality, qualityReceipt, serviceAccrual);
        taxService = new com.alphaxine.alphavyne.fi.internal.service.TaxService(records, p.config());
        invoices = new InvoiceService(records, p.posting(), p.links(), purchaseRules, p.config(), p.md(), taxService);
        com.alphaxine.alphavyne.mm.internal.service.ReservationService reservations = new com.alphaxine.alphavyne.mm.internal.service.ReservationService(records, stock, p.config(), p.org(), costChecks, p.links(), p.numbering(), p.audit(), p.clock());
        reservationService = reservations;
        MovementService movements = new MovementService(stock, p.posting(), reservations);
        receivables = new ReceivablesService(p.subledger());
        taxSplits.add(new com.alphaxine.alphavyne.sd.internal.service.SalesInvoiceTaxSplit(records));
        tdsService = new com.alphaxine.alphavyne.fi.internal.service.TdsService(records, p.config(), tdsPositions);
        tdsReceivable = new com.alphaxine.alphavyne.fi.internal.service.TdsReceivableService(tdsService, records, p.posting(), p.subledger(), p.numbering(), p.config(), taxSplits, p.audit(), p.clock());
        tdsWriteoff = new com.alphaxine.alphavyne.fi.internal.service.TdsWriteoffService(records, p.posting(), p.config(), tdsReceivable, p.audit(), p.clock());
        taxSplits.add(new com.alphaxine.alphavyne.mm.internal.service.VendorInvoiceTaxSplit(records));
        tdsPayable = new com.alphaxine.alphavyne.fi.internal.service.TdsPayableService(tdsService, records, p.posting(), p.subledger(), p.numbering(), p.config(), p.org(), taxSplits, p.audit(), p.clock());
        payruns = new PaymentRunService(p.subledger(), p.posting(), p.config(), p.org(), records, tdsPayable);
        cash = new CashApplicationService(p.subledger(), p.posting(), records, p.config(), p.org(), tdsReceivable);
        statements = new CustomerStatementService(p.subledger(), cash, p.config(), p.org());
        bank = new BankReconciliationService(records, p.config(), p.org());
        vendorStatements = new VendorStatementService(p.subledger(), p.org());
        pricing = new PricingService(records, p.config());
        plm = new PlmService(records, p.config());
        plmRules = new com.alphaxine.alphavyne.plm.internal.service.PlmDesignRules(records, plm, p.config());
        plmDepth = com.alphaxine.alphavyne.plm.internal.service.PlmDepth.create(records, p.config(), p.clock(), plm);
        scheduling = new com.alphaxine.alphavyne.pp.internal.service.SchedulingService(records, plm, p.config(), p.clock());
        salesOrders = new SalesOrderService(records, p.org(), pricing, p.config(), receivables, stock, p.audit(), p.clock(), List.of(new com.alphaxine.alphavyne.mm.internal.service.PurchaseSupply(records), new com.alphaxine.alphavyne.pp.internal.service.ProductionSupply(records, scheduling)));
        deliveries = new DeliveryService(records, salesOrders, stock, warehouse, p.posting(), p.links());
        billing = new BillingService(records, salesOrders, stock, p.posting(), receivables, p.links(), p.clock(), taxService);
        crmRules = new CrmRules(records, p.config(), p.clock());
        certificates = new com.alphaxine.alphavyne.qm.internal.service.CertificateService(records, p.clock());
        spc = new com.alphaxine.alphavyne.qm.internal.service.SpcService(records, p.config());
        supplierQuality = new com.alphaxine.alphavyne.qm.internal.service.SupplierQualityService(records, p.config());
        auditExport = new com.alphaxine.alphavyne.qm.internal.service.AuditExportService(records, (com.alphaxine.alphavyne.platform.audit.api.AuditReader) p.audit(), certificates, p.clock());
        costing = new CostingService(records, p.numbering(), p.org(), plm, stock, p.clock());
        internalOrders = new com.alphaxine.alphavyne.co.internal.service.InternalOrderService(records, costing, p.org(), p.config());
        abc = new com.alphaxine.alphavyne.co.internal.service.ActivityCostingService(records, costing, p.org());
        hierarchies = new com.alphaxine.alphavyne.co.internal.service.HierarchyService(records, costing, p.org());
        planning = new com.alphaxine.alphavyne.co.internal.service.PlanningService(records, p.org(), p.config(), p.clock());
        production = new ProductionService(records, stock, p.posting(), costing, plm, p.org(), quality, p.config(), p.clock(), reservations);
        instruments = new com.alphaxine.alphavyne.pm.internal.service.InstrumentRegisterService(records, p.config(), p.audit(), p.clock());
        calibration = new com.alphaxine.alphavyne.qm.internal.service.CalibrationService(records, instruments, p.config(), p.numbering(), p.audit(), p.clock());
        compliance = new com.alphaxine.alphavyne.pm.internal.service.ComplianceService(records, p.clock());
        reliability = new com.alphaxine.alphavyne.pm.internal.service.ReliabilityService(records, p.config(), p.clock());
        twins = new com.alphaxine.alphavyne.pm.internal.service.DigitalTwinService(records, p.config(), p.clock(), List.of(new com.alphaxine.alphavyne.pm.internal.service.LocalTwinProvider(records, p.config(), p.clock())));
        predictive = new com.alphaxine.alphavyne.pm.internal.service.PredictiveService(records, p.config(), p.numbering(), p.audit(), p.clock(), List.of(new com.alphaxine.alphavyne.pm.internal.service.HeuristicFailurePrediction()));
        warranty = new com.alphaxine.alphavyne.qm.internal.service.WarrantyService(records, p.config(), p.clock(), List.of(new com.alphaxine.alphavyne.qm.internal.service.LexicalDefectNlp()), deliveryLookups);
        vision = new com.alphaxine.alphavyne.qm.internal.service.VisionService(records, p.config(), p.numbering(), p.audit(), p.clock(), List.of(new com.alphaxine.alphavyne.qm.internal.service.StubVisionProvider()), visionLookups);
        maintenance = new MaintenanceService(records, stock, p.posting(), costing, p.org(), p.clock(), p.config(), reservations);
        funcLocs = new com.alphaxine.alphavyne.pm.internal.service.FunctionalLocationService(records);
        sensorRollup = new com.alphaxine.alphavyne.pm.internal.service.SensorRollupService(records, p.config(), p.numbering(), p.clock());
        projects = new ProjectService(records, costing, p.org(), p.config());
        serviceBookings.addAll(List.of(new com.alphaxine.alphavyne.co.internal.service.CostCentreBooking(costing), new com.alphaxine.alphavyne.ps.internal.service.ProjectCostBooking(records, p.numbering(), projects), new com.alphaxine.alphavyne.pp.internal.service.ProductionOrderBooking(records), new com.alphaxine.alphavyne.pm.internal.service.MaintenanceOrderBooking(records, costing)));
        grir = new com.alphaxine.alphavyne.mm.internal.service.GrIrReport(records);
        evm = new com.alphaxine.alphavyne.ps.internal.service.EvmService(records, p.config(), p.clock());
        gates = new com.alphaxine.alphavyne.ps.internal.service.StageGateService(records);
        portfolio = new com.alphaxine.alphavyne.ps.internal.service.PortfolioService(records, p.config(), evm, gates);
        projectBilling = new com.alphaxine.alphavyne.sd.internal.service.ProjectBillingService(records, p.posting(), p.numbering(), p.clock());
        billingPlans = new com.alphaxine.alphavyne.ps.internal.service.BillingPlanService(records, p.config(), projectBilling, evm, p.clock());
        networks = new com.alphaxine.alphavyne.ps.internal.service.NetworkService(records, p.config());
        changeOrders = new com.alphaxine.alphavyne.ps.internal.service.ChangeOrderService(records, p.clock(), networks);
        resources = new com.alphaxine.alphavyne.ps.internal.service.ResourceService(records, networks);
        posting = p.posting();
        hcmCore = new HcmCore(records, p.numbering(), p.config(), p.audit(), p.clock(), List.of(new LogOnlyOutboundAdapter()));
        people = new PeopleService(hcmCore, p.org());
        hcmRules = new RulesService(hcmCore);
        onboarding = new OnboardingService(hcmCore);
        rewards = new RewardsService(hcmCore, p.org());
        recruiting = new RecruitingService(hcmCore, p.org(), people, onboarding, rewards, hcmRules);
        performance = new PerformanceService(hcmCore);
        talent = new TalentService(hcmCore);
        learning = new LearningService(hcmCore);
        workforce = new WorkforceService(hcmCore, p.org(), learning, talent);
        nurture = new NurtureService(hcmCore);
        punchClock = new ClockService(hcmCore, people);
        labour = new LabourHoursService(hcmCore);
        costRates = new com.alphaxine.alphavyne.co.internal.service.CostRateService(records);
        labourCost = new com.alphaxine.alphavyne.ps.internal.service.LabourCostService(records, labour, costRates, projects, p.numbering(), p.config(), p.audit());
        wip = new com.alphaxine.alphavyne.ps.internal.service.WipService(records, labour, labourCost, projectBilling, p.config());
        profitability = new com.alphaxine.alphavyne.co.internal.service.ProfitabilityService(List.of(new com.alphaxine.alphavyne.sd.internal.service.SalesProfitabilitySource(records), new com.alphaxine.alphavyne.ps.internal.service.ProjectProfitabilitySource(records, labourCost, labour)), p.config());
        payroll = new PayrollService(hcmCore, List.of(new NoPayrollEngine()), p.posting(), "dev");
        scope = new ScopeService(hcmCore);
        self = new SelfService(hcmCore, people);
        taxInbound = new com.alphaxine.alphavyne.fi.internal.service.TaxInboundService(List.of(new com.alphaxine.alphavyne.mm.internal.service.VendorInvoiceBookLookup(records)), p.config());
        taxProviders = new com.alphaxine.alphavyne.fi.internal.service.TaxProviderService(List.of(new com.alphaxine.alphavyne.fi.internal.service.StubEInvoiceProvider(), new com.alphaxine.alphavyne.fi.internal.service.StubEWayBillProvider(), new com.alphaxine.alphavyne.fi.internal.service.StubReturnFilingProvider()), p.config());
        List<DocHook> hooks = new ArrayList<>(List.of(new SrcHooks.Router(sourcing, srcKit),
                new WmHooks.BinHook(warehouse), new WmHooks.TaskHook(warehouse),
                new MmHooks.SetupHook(stock), new MmHooks.PrHook(purchaseRules), new MmHooks.PoHook(purchaseRules), new MmHooks.GrHook(receiving), new MmHooks.IvHook(invoices), new MmHooks.MoveHook(movements), new MmHooks.ResvHook(reservations),
                new com.alphaxine.alphavyne.fi.internal.service.FiTaxHooks.RequestHook(taxProviders), new com.alphaxine.alphavyne.fi.internal.service.FiTaxHooks.InboundHook(taxInbound),
                new FiPayRunHook(this.payruns), new FiBankHook(bank), new FiVendorStatementHook(vendorStatements), new FiArHooks.ReceiptHook(cash), new FiArHooks.DunningHook(cash),
                new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.EntryHook(tdsReceivable), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.WriteoffHook(tdsWriteoff), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.ExceptionHook(), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.ChallanHook(tdsPayable),
                new SdHooks.ConditionHook(), new SdHooks.QuotationHook(salesOrders), new SdHooks.OrderHook(salesOrders), new SdHooks.DeliveryHook(deliveries), new SdHooks.BillingHook(billing),
                new SdHooks.ReturnHook(billing), new SdHooks.CreditMemoHook(billing),
                new CrmHooks.LeadHook(crmRules), new CrmHooks.ContactHook(), new CrmHooks.OpportunityHook(crmRules), new CrmHooks.ActivityHook(p.clock()), new CrmHooks.TicketHook(crmRules), new CrmHooks.CampaignHook(crmRules),
                new PlmHooks.BomHook(plm), new PlmHooks.RoutingHook(plm), new PlmHooks.ChangeHook(plmRules), new PlmHooks.ChangeRequestHook(), new PlmHooks.BaselineHook(plmRules), new PlmHooks.VariantFamilyHook(plmRules),
                new CoHooks.ActualHook(costing, internalOrders), new CoHooks.OrderHook(internalOrders), new CoHooks.PlanHook(planning), new CoHooks.CycleHook(costing), new CoHooks.RunHook(costing), new CoHooks.EstimateHook(costing), new CoHooks.CostRunHook(costing), new CoHooks.AbcHook(abc), new CoHooks.HierarchyHook(hierarchies),
                new QmHooks.PlanHook(quality), new QmHooks.LotHook(quality, calibration), new QmHooks.CalHook(calibration), new QmHooks.NcrHook(), new QmHooks.CertHook(certificates), new QmHooks.WarrantyHook(warranty), new QmHooks.VisionHook(vision), new QmHooks.SpcParamHook(spc), new QmHooks.SpcSampleHook(spc), new PpHooks.OrderHook(production),
                new PmHooks.EquipmentHook(maintenance, twins), new PmHooks.PlanHook(maintenance), new PmHooks.NotificationHook(maintenance), new PmHooks.OrderHook(maintenance), new PmHooks.StatInspectionHook(compliance), new PmHooks.SensorProfileHook(predictive), new PmHooks.SensorReadingHook(), new PmHooks.FuncLocHook(funcLocs), new PmHooks.StrategyHook(maintenance.planning()), new PmHooks.SensorAggHook(),
                new PsHooks.ProjectHook(projects), new PsHooks.CostHook(projects), new PsHooks.ProgressHook(evm), new PsHooks.BillPlanHook(billingPlans), new PsHooks.ChangeOrderHook(changeOrders), new PsHooks.GateReviewHook(gates), new PsHooks.NetworkHook(networks), new PsHooks.TemplateHook(new com.alphaxine.alphavyne.ps.internal.service.TemplateRules()), new SdHooks.ProjectInvoiceHook(),
                new HcmHooks.Router(List.of(people, new StructureService(hcmCore, p.org()), onboarding, rewards, recruiting, performance, talent, learning, workforce, new OutboundService(hcmCore), nurture, punchClock, payroll), hcmRules)));
        hooks.addAll(plmDepth.hooks());
        extendHooks(hooks);
        engine = new DocEngineImpl(types, hooks, records, p.numbering(), p.links(), p.audit(), workflow, outbox, p.md(), p.org(), p.clock());
        decisions = new ApprovalDecisionService(workflow, List.of(engine), p.audit(), p.clock());
        refs = new ReferenceService(types, records, engine, p.audit(), p.clock());
        purchasingFlows = new PurchasingFlows(engine, sourcing, sourcing, p.clock());
        sdFlows = new SdFlows(engine, p.clock());
        crm = new CrmFlows(engine, crmRules, sdFlows, receivables);
        crmForecast = new com.alphaxine.alphavyne.crm.internal.service.ForecastService(engine, records, p.config());
        plmFlows = new PlmFlows(engine);
        plmDesign = new com.alphaxine.alphavyne.plm.internal.service.PlmDesignService(engine, records, plm, p.config(), plmRules);
        plmTrace = new com.alphaxine.alphavyne.plm.internal.service.PlmTraceFlows(engine, p.config());
        qmFlows = new QmFlows(engine, quality);
        pmFlows = new PmFlows(engine, maintenance, instruments, p.config(), records);
        mrp = new MrpService(engine, records, plm, stock, sdFlows, p.org(), p.numbering(), p.clock(), p.config());
        templates = new com.alphaxine.alphavyne.ps.internal.service.TemplateService(engine);
        capa = new com.alphaxine.alphavyne.qm.internal.service.CapaService(records, p.config(), outbox, p.clock());
        spares = new com.alphaxine.alphavyne.pm.internal.service.SparesService(records, stock, maintenance, engine, p.org(), p.md(), p.config(), p.clock());
        rework = new com.alphaxine.alphavyne.pp.internal.service.ReworkService(engine, records, scheduling, p.config(), p.clock(), quality);
        alerts = new com.alphaxine.alphavyne.pp.internal.service.AlertService(records, scheduling, stock, p.config(), p.numbering(), p.clock(), outbox);
        alertNotifier = new com.alphaxine.alphavyne.pp.internal.service.AlertNotifier(records, p.config(), List.of(new com.alphaxine.alphavyne.pp.internal.service.LogAlertChannel()), p.clock());
        subs.add(alertNotifier);
        oee = new com.alphaxine.alphavyne.pp.internal.service.OeeService(records, scheduling);
        p.numbering().ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "test");
        p.numbering().ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "test");
        p.numbering().ensureRange(StockService.MATDOC_RANGE, "*", 0, "MD-", 9, "test");
        for (DocTypeProvider t : types) for (var d : t.docTypes()) p.numbering().ensureRange(d.numberKey(), "*", 0, d.prefix() + "-", 7, "test");
        for (var k : new MmConfigKeys().keys()) if (k.defaultValue() != null) p.config().values.putIfAbsent(k.key(), k.defaultValue());
        p.config().values.putIfAbsent("pp.sched.default_hours_per_day", 8L); p.config().values.putIfAbsent("sd.atp.include_supply", true); p.config().values.putIfAbsent("sd.atp.include_capable_to_promise", true);
        p.config().values.put(MmConfigKeys.PRICE_CONTROL, "MOVING_AVERAGE");
        for (String k : new String[] {MmConfigKeys.PRICE_TOL, MmConfigKeys.VALUE_TOL, MmConfigKeys.QTY_TOL, MmConfigKeys.OVER_DELIVERY}) p.config().values.put(k, 0L);
        for (var k : new com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys().keys()) if ((k.key().startsWith("fi.tds.") || k.key().equals("i18n.period_label")) && k.defaultValue() != null) p.config().values.putIfAbsent(k.key(), k.defaultValue());
        p.config().values.put("fi.ap.payment_terms_days", 30L);
        p.config().values.put("fi.ar.payment_terms_days", 30L);
        for (var k : new PlmConfigKeys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new PpModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new PsModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.co.internal.config.CoModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new HcmModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new QmConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new CrmConfigKeys().keys()) p.config().values.put(k.key(), k.defaultValue());
        p.config().values.put(SdConfigKeys.REQUIRE_PRICE, true); p.config().values.put(SdConfigKeys.ALLOW_MANUAL, true); p.config().values.put(SdConfigKeys.ATP_BLOCK, false); p.config().values.put(SdConfigKeys.CREDIT_ENFORCE, true);
    }

    /** Subclasses (later modules) add their hooks before the engine is built. */
    protected void extendHooks(List<DocHook> hooks) {}

    public static Parts inMemoryParts(FiEnv fi) {
        NumberingService numbering = new NumberingService(new InMemoryNumberRangeStore(), fi.audit);
        return new Parts(fi.clock, fi.audit, new InMemoryRecordStores(), numbering, fi.links, fi.masterData, fi.org, fi.posting, fi.subledger, new P2pEnv.FakeConfig());
    }

    /** As {@link #inMemory()} with a clock the test can advance (the ledger side keeps its own fixed clock). */
    public static ErpEnv inMemory(java.time.Clock clock) {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        Parts base = inMemoryParts(fi);
        ErpEnv e = new ErpEnv(new Parts(clock, base.audit(), base.records(), base.numbering(), base.links(), base.md(), base.org(), base.posting(), base.subledger(), base.config()));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        return e;
    }

    public static ErpEnv inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        ErpEnv e = new ErpEnv(inMemoryParts(fi));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        return e;
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------------------------

    public Doc act(String module, String kind, String number, String action, Principal by) { return engine.transition(module, kind, number, action, Map.of(), by); }

    public Doc approve(String module, String kind, String number) {
        var req = workflow.latest(module + "." + kind, number).orElseThrow();
        decisions.decide(req.id(), true, "ok", approver);
        return engine.get(module, kind, number, approver);
    }

    public void chain(String docType, String... permissions) {
        List<WorkflowService.StepIn> steps = new ArrayList<>();
        int i = 1;
        for (String perm : permissions) steps.add(new WorkflowService.StepIn(i++, perm, "Step " + perm));
        workflow.createChain(new WorkflowService.ChainIn(docType, "*", "*", 0L, null, steps, "test", true), "admin");
    }

    public String partner(String role) {
        return p.md().createPartner(new MasterDataService.PartnerRequest("ORGANISATION", role + " Co", null, "IN", null, null, null, null, List.of(role), null, null), "test").number();
    }

    public String material(String name, String uom) { return p.md().createMaterial(new MasterDataService.MaterialRequest(name + " (test)", "RAW", uom, null, null), "test").number(); }

    public Doc create(String module, String kind, Map<String, Object> header, List<Map<String, Object>> lines) { return engine.create(module, kind, header, lines, user); }

    public static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) out.put(String.valueOf(kv[i]), kv[i + 1]);
        return out;
    }
}
