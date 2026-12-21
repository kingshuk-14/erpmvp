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
import com.alphaxine.alphavyne.crm.internal.service.CrmA1Hooks;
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
    public final com.alphaxine.alphavyne.mm.internal.service.MmB2Rules mmB2;
    public final com.alphaxine.alphavyne.mm.internal.service.MmB2Docs mmB2Docs;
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
    public final com.alphaxine.alphavyne.fi.internal.service.PayablesControls payControls;
    public final com.alphaxine.alphavyne.fi.internal.service.PaymentTermsService termsService;
    /** The invoice tax splits Finance can find (Sales publishes its billing documents; a test may add a fake). */
    public final List<com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit> taxSplits = new ArrayList<>();
    public final CustomerStatementService statements;
    public final BankReconciliationService bank;
    public final VendorStatementService vendorStatements;
    public final CrmRules crmRules;
    public final com.alphaxine.alphavyne.sd.internal.service.SdA1Service sdA1;
    /** The approval triggers of Sales; wave B1 adds the margin trigger once costing exists. */
    public final List<com.alphaxine.alphavyne.sd.api.SdApprovalTrigger> sdTriggers = new java.util.ArrayList<>();
    public final com.alphaxine.alphavyne.mm.internal.service.PoChangeService poChanges;
    public final com.alphaxine.alphavyne.crm.internal.service.CrmA1Service crmA1;
    public final com.alphaxine.alphavyne.crm.internal.service.CrmA1Flows crmA1Flows;
    public final com.alphaxine.alphavyne.crm.internal.service.CustomFieldService customFields;
    public final PlmService plm;
    public final com.alphaxine.alphavyne.plm.internal.service.PlmDepth plmDepth;
    public final com.alphaxine.alphavyne.pp.internal.service.SchedulingService scheduling;
    public final CostingService costing;
    public final com.alphaxine.alphavyne.co.internal.service.CoControlService coControls;
    public final com.alphaxine.alphavyne.co.internal.service.StatKeyService statKeys;
    public final com.alphaxine.alphavyne.co.internal.service.AllocationExtService allocExt;
    public final com.alphaxine.alphavyne.co.internal.service.RepostService repost;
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
    /** The adapters HcmCore sees; a test may add one (the list is live). */
    public final List<com.alphaxine.alphavyne.hcm.api.HrOutboundAdapter> hcmAdapters = new java.util.ArrayList<>(List.of(new LogOnlyOutboundAdapter()));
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
    public com.alphaxine.alphavyne.ps.internal.service.ProjectAccess psAccess;
    public com.alphaxine.alphavyne.ps.internal.service.AvailabilityControl psAvc;
    public com.alphaxine.alphavyne.ps.internal.service.StructureRules psStructure;
    public com.alphaxine.alphavyne.ps.internal.service.CloseChecks psClose;
    public com.alphaxine.alphavyne.ps.internal.service.MilestoneService psMilestones;
    public com.alphaxine.alphavyne.ps.internal.service.BudgetService psBudgets;
    public com.alphaxine.alphavyne.ps.internal.service.PlanService psPlans;
    public com.alphaxine.alphavyne.ps.internal.service.ProjectReportService psReports;
    public com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService psRecon;
    public final com.alphaxine.alphavyne.ps.internal.service.WipService wip;
    public final com.alphaxine.alphavyne.co.internal.service.ProfitabilityService profitability;
    public final PayrollService payroll;
    public final A1Service a1;
    public final A1Reports a1Reports;
    public final B1OrgService b1Org;
    public final B1TimeService b1Time;
    public final B1ServiceService b1Service;
    public final B1TalentService b1Talent;
    public final B1PrivacyService b1Privacy;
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
    public com.alphaxine.alphavyne.fi.internal.service.GstService gstService;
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
    /** Sum of debit less credit over every account of the company (wave 9b): zero while the ledger is balanced. */
    public java.util.function.LongSupplier ledgerNet = () -> { throw new IllegalStateException("no ledger probe set"); };

    /** The platform PAN check with the signed holder letters (A-785): same TaxIdCheck as MasterDataService.panProblem, without the configuration store. */
    public static final com.alphaxine.alphavyne.platform.masterdata.api.TaxIdValidator PAN_CHECK = pan -> {
        var r = new com.alphaxine.alphavyne.platform.masterdata.internal.TaxIdCheck(java.util.Set.of(), java.util.Set.of("A", "B", "C", "F", "G", "H", "J", "K", "L", "P", "T")).check(pan);
        return r.ok() && r.kind() == com.alphaxine.alphavyne.platform.masterdata.internal.TaxIdCheck.Kind.PAN ? null : String.join(" ", r.problems());
    };

    public ErpEnv(Parts p) { this(p, new com.alphaxine.alphavyne.fi.InMemoryTdsPositionStore()); }

    /** @param tdsPositions the threshold counter store: in memory for unit scenarios, the JDBC one on PostgreSQL */
    public ErpEnv(Parts p, com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore tdsPositions) {
        this.p = p;
        this.tdsPositions = tdsPositions;
        types = List.of(new FiDocTypes(), new MmDocTypes(), new com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes(), new com.alphaxine.alphavyne.mm.api.MmAwardTypes(), new WmDocTypes(), new SrcDocTypes(), new SdDocTypes(), new CrmDocTypes(), new PlmDocTypes(), new CoDocTypes(), new QmDocTypes(), new PpDocTypes(), new PmDocTypes(), new PsDocTypes(), new HcmDocTypes(), new com.alphaxine.alphavyne.platform.notify.api.NotifyTypes(), new com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes(), new com.alphaxine.alphavyne.platform.privacy.api.OpsDrillTypes());
        List<PermissionProvider> perms = List.of(new FiPermissions(), new FiAssetPermissions(), new com.alphaxine.alphavyne.fi.api.FiA1Permissions(), new com.alphaxine.alphavyne.co.api.CoA1Permissions(), new MmPermissions(), new com.alphaxine.alphavyne.mm.api.MmMaterialsPermissions(), new com.alphaxine.alphavyne.mm.api.MmAwardPermissions(), new com.alphaxine.alphavyne.mm.api.MmB2Permissions(), new WmPermissions(), new SrcPermissions(), new SdPermissions(), new CrmPermissions(), new PlmPermissions(), new CoPermissions(), new QmPermissions(), new PpPermissions(), new PmPermissions(), new PsPermissions(), new HcmPermissions(), new com.alphaxine.alphavyne.hcm.api.HcmB1Permissions(), new WorkflowPermissions(), new RecordPermissions(), new com.alphaxine.alphavyne.platform.notify.api.NotifyPermissions());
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
        gstService = new com.alphaxine.alphavyne.fi.internal.service.GstService(records, p.config(), taxService, p.clock());
        invoices = new InvoiceService(records, p.posting(), p.links(), purchaseRules, p.config(), p.md(), taxService, gstService);
        mmB2 = new com.alphaxine.alphavyne.mm.internal.service.MmB2Rules(records, p.config());
        mmB2Docs = new com.alphaxine.alphavyne.mm.internal.service.MmB2Docs(records, p.config(), purchaseRules);
        purchaseRules.setB2(mmB2); receiving.setB2Docs(mmB2Docs); invoices.setB2Docs(mmB2Docs);
        com.alphaxine.alphavyne.mm.internal.service.ReservationService reservations = new com.alphaxine.alphavyne.mm.internal.service.ReservationService(records, stock, p.config(), p.org(), costChecks, p.links(), p.numbering(), p.audit(), p.clock());
        reservationService = reservations;
        MovementService movements = new MovementService(stock, p.posting(), reservations);
        receivables = new ReceivablesService(p.subledger());
        taxSplits.add(new com.alphaxine.alphavyne.sd.internal.service.SalesInvoiceTaxSplit(records));
        tdsService = new com.alphaxine.alphavyne.fi.internal.service.TdsService(records, p.config(), tdsPositions, PAN_CHECK);
        tdsReceivable = new com.alphaxine.alphavyne.fi.internal.service.TdsReceivableService(tdsService, records, p.posting(), p.subledger(), p.numbering(), p.config(), taxSplits, p.audit(), p.clock());
        tdsWriteoff = new com.alphaxine.alphavyne.fi.internal.service.TdsWriteoffService(records, p.posting(), p.config(), tdsReceivable, p.audit(), p.clock());
        taxSplits.add(new com.alphaxine.alphavyne.mm.internal.service.VendorInvoiceTaxSplit(records));
        taxSplits.add(new com.alphaxine.alphavyne.fi.internal.service.NonPoInvoiceTaxSplit(records));
        tdsPayable = new com.alphaxine.alphavyne.fi.internal.service.TdsPayableService(tdsService, records, p.posting(), p.subledger(), p.numbering(), p.config(), p.org(), taxSplits, p.audit(), p.clock());
        termsService = new com.alphaxine.alphavyne.fi.internal.service.PaymentTermsService(records, p.config());
        payControls = new com.alphaxine.alphavyne.fi.internal.service.PayablesControls(p.config(), records, p.org());
        payruns = new PaymentRunService(p.subledger(), p.posting(), p.config(), p.org(), records, tdsPayable, termsService, payControls);
        com.alphaxine.alphavyne.sd.internal.service.FxSupport sdFx = new com.alphaxine.alphavyne.sd.internal.service.FxSupport(p.md(), p.md(), p.org(), p.config());
        cash = new CashApplicationService(p.subledger(), p.posting(), records, p.config(), p.org(), tdsReceivable, new com.alphaxine.alphavyne.fi.internal.service.FxConverter(p.md(), p.md()), termsService);
        statements = new CustomerStatementService(p.subledger(), cash, p.config(), p.org());
        bank = new BankReconciliationService(records, p.config(), p.org());
        vendorStatements = new VendorStatementService(p.subledger(), p.org());
        pricing = new PricingService(records, p.config());
        plm = new PlmService(records, p.config());
        plmRules = new com.alphaxine.alphavyne.plm.internal.service.PlmDesignRules(records, plm, p.config());
        plmDepth = com.alphaxine.alphavyne.plm.internal.service.PlmDepth.create(records, p.config(), p.clock(), plm);
        scheduling = new com.alphaxine.alphavyne.pp.internal.service.SchedulingService(records, plm, p.config(), p.clock());
        salesOrders = new SalesOrderService(records, p.org(), pricing, p.config(), receivables, stock, p.audit(), p.clock(), List.of(new com.alphaxine.alphavyne.mm.internal.service.PurchaseSupply(records), new com.alphaxine.alphavyne.pp.internal.service.ProductionSupply(records, scheduling)), sdFx);
        deliveries = new DeliveryService(records, salesOrders, stock, warehouse, p.posting(), p.links());
        deliveries.setConfig(p.config());
        billing = new BillingService(records, salesOrders, stock, p.posting(), receivables, p.links(), p.clock(), taxService, gstService, sdFx);
        crmRules = new CrmRules(records, p.config(), p.clock());
        poChanges = new com.alphaxine.alphavyne.mm.internal.service.PoChangeService(records, p.config(), p.audit(), p.clock());
        sdTriggers.add(new com.alphaxine.alphavyne.sd.internal.service.SdBuiltinTriggers(p.config()));
        sdA1 = new com.alphaxine.alphavyne.sd.internal.service.SdA1Service(records, p.config(), p.md(), p.audit(), p.clock(), salesOrders, sdTriggers);
        crmA1 = new com.alphaxine.alphavyne.crm.internal.service.CrmA1Service(records, p.config(), p.clock(), outbox, p.audit());
        certificates = new com.alphaxine.alphavyne.qm.internal.service.CertificateService(records, p.clock());
        spc = new com.alphaxine.alphavyne.qm.internal.service.SpcService(records, p.config());
        supplierQuality = new com.alphaxine.alphavyne.qm.internal.service.SupplierQualityService(records, p.config());
        auditExport = new com.alphaxine.alphavyne.qm.internal.service.AuditExportService(records, (com.alphaxine.alphavyne.platform.audit.api.AuditReader) p.audit(), certificates, p.clock());
        coControls = new com.alphaxine.alphavyne.co.internal.service.CoControlService(records, p.config());
        costing = new CostingService(records, p.numbering(), p.org(), plm, stock, p.clock(), coControls);
        statKeys = new com.alphaxine.alphavyne.co.internal.service.StatKeyService(records, p.org());
        allocExt = new com.alphaxine.alphavyne.co.internal.service.AllocationExtService(records, costing, statKeys, p.org());
        repost = new com.alphaxine.alphavyne.co.internal.service.RepostService(costing, p.org(), p.config(), records);
        internalOrders = new com.alphaxine.alphavyne.co.internal.service.InternalOrderService(records, costing, p.org(), p.config());
        abc = new com.alphaxine.alphavyne.co.internal.service.ActivityCostingService(records, costing, p.org());
        hierarchies = new com.alphaxine.alphavyne.co.internal.service.HierarchyService(records, costing, p.org());
        planning = new com.alphaxine.alphavyne.co.internal.service.PlanningService(records, p.org(), p.config(), p.clock(), coControls);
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
        psAccess = new com.alphaxine.alphavyne.ps.internal.service.ProjectAccess(records, p.config(), p.clock());
        psAvc = new com.alphaxine.alphavyne.ps.internal.service.AvailabilityControl(records, p.config(), new com.alphaxine.alphavyne.mm.internal.service.ProjectCommitments(records, p.config()));
        psStructure = new com.alphaxine.alphavyne.ps.internal.service.StructureRules(records, p.config(), p.audit(), p.clock(), psAccess, psAvc);
        psClose = new com.alphaxine.alphavyne.ps.internal.service.CloseChecks(records, p.config(), psAvc, p.clock());
        projects = new ProjectService(records, costing, p.org(), p.config(), psStructure, psAvc, psClose);
        serviceBookings.addAll(List.of(new com.alphaxine.alphavyne.co.internal.service.CostCentreBooking(costing), new com.alphaxine.alphavyne.ps.internal.service.ProjectCostBooking(records, p.numbering(), projects), new com.alphaxine.alphavyne.pp.internal.service.ProductionOrderBooking(records), new com.alphaxine.alphavyne.pm.internal.service.MaintenanceOrderBooking(records, costing)));
        grir = new com.alphaxine.alphavyne.mm.internal.service.GrIrReport(records);
        evm = new com.alphaxine.alphavyne.ps.internal.service.EvmService(records, p.config(), p.clock());
        gates = new com.alphaxine.alphavyne.ps.internal.service.StageGateService(records);
        portfolio = new com.alphaxine.alphavyne.ps.internal.service.PortfolioService(records, p.config(), evm, gates);
        projectBilling = new com.alphaxine.alphavyne.sd.internal.service.ProjectBillingService(records, p.posting(), p.numbering(), p.clock());
        billingPlans = new com.alphaxine.alphavyne.ps.internal.service.BillingPlanService(records, p.config(), projectBilling, evm, p.clock(), psStructure);
        psMilestones = new com.alphaxine.alphavyne.ps.internal.service.MilestoneService(records, outbox, p.clock());
        psBudgets = new com.alphaxine.alphavyne.ps.internal.service.BudgetService(records, p.clock());
        psPlans = new com.alphaxine.alphavyne.ps.internal.service.PlanService(records, p.config());
        networks = new com.alphaxine.alphavyne.ps.internal.service.NetworkService(records, p.config());
        changeOrders = new com.alphaxine.alphavyne.ps.internal.service.ChangeOrderService(records, p.clock(), networks);
        resources = new com.alphaxine.alphavyne.ps.internal.service.ResourceService(records, networks);
        posting = p.posting();
        hcmCore = new HcmCore(records, p.numbering(), p.config(), p.audit(), p.clock(), hcmAdapters);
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
        a1 = new A1Service(hcmCore, people);
        a1Reports = new A1Reports(hcmCore, people, new ScopeService(hcmCore), outbox);
        scope = new ScopeService(hcmCore);
        b1Org = new B1OrgService(hcmCore, people, p.org());
        b1Time = new B1TimeService(hcmCore, people, scope);
        b1Service = new B1ServiceService(hcmCore, scope);
        b1Talent = new B1TalentService(hcmCore, scope);
        b1Privacy = new B1PrivacyService(hcmCore, scope);
        self = new SelfService(hcmCore, people);
        taxInbound = new com.alphaxine.alphavyne.fi.internal.service.TaxInboundService(List.of(new com.alphaxine.alphavyne.mm.internal.service.VendorInvoiceBookLookup(records)), p.config());
        taxProviders = new com.alphaxine.alphavyne.fi.internal.service.TaxProviderService(List.of(new com.alphaxine.alphavyne.fi.internal.service.StubEInvoiceProvider(), new com.alphaxine.alphavyne.fi.internal.service.StubEWayBillProvider(), new com.alphaxine.alphavyne.fi.internal.service.StubReturnFilingProvider()), p.config());
        List<DocHook> hooks = new ArrayList<>(List.of(new SrcHooks.Router(sourcing, srcKit),
                new WmHooks.BinHook(warehouse), new WmHooks.TaskHook(warehouse),
                new MmHooks.SetupHook(stock), new MmHooks.PrHook(purchaseRules, mmB2), new MmHooks.PoHook(purchaseRules, List.of(), mmB2), new MmHooks.PoChangeHook(poChanges), new MmHooks.B2DocHook(mmB2Docs), new MmHooks.GrHook(receiving), new MmHooks.IvHook(invoices), new MmHooks.MoveHook(movements), new MmHooks.ResvHook(reservations),
                new com.alphaxine.alphavyne.fi.internal.service.FiTaxHooks.RequestHook(taxProviders), new com.alphaxine.alphavyne.fi.internal.service.FiTaxHooks.InboundHook(taxInbound),
                new FiPayRunHook(this.payruns), new FiBankHook(bank), new FiVendorStatementHook(vendorStatements), new FiArHooks.ReceiptHook(cash), new FiArHooks.DunningHook(cash),
                new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.EntryHook(tdsReceivable), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.WriteoffHook(tdsWriteoff), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.ExceptionHook(), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.ChallanHook(tdsPayable), new com.alphaxine.alphavyne.fi.internal.service.FiTdsHooks.CreditLinkHook(tdsPayable),
                new SdHooks.ConditionHook(), new SdHooks.QuotationHook(salesOrders, sdA1), new SdHooks.OrderChangeHook(sdA1), new SdHooks.OrderHook(salesOrders, sdA1), new SdHooks.DeliveryHook(deliveries), new SdHooks.BillingHook(billing),
                new SdHooks.ReturnHook(billing), new SdHooks.CreditMemoHook(billing),
                new CrmHooks.LeadHook(crmRules, crmA1), new CrmHooks.ContactHook(), new CrmHooks.OpportunityHook(crmRules, crmA1), new CrmHooks.ActivityHook(p.clock()), new CrmHooks.TicketHook(crmRules, crmA1), new CrmHooks.CampaignHook(crmRules),
                new CrmA1Hooks.AccountHook(crmA1), new CrmA1Hooks.TeamHook(crmA1), new CrmA1Hooks.EntitlementHook(crmA1), new CrmA1Hooks.QuoteHook(crmA1),
                new PlmHooks.BomHook(plm), new PlmHooks.RoutingHook(plm), new PlmHooks.ChangeHook(plmRules), new PlmHooks.ChangeRequestHook(), new PlmHooks.BaselineHook(plmRules), new PlmHooks.VariantFamilyHook(plmRules),
                new CoHooks.ActualHook(costing, internalOrders), new CoHooks.OrderHook(internalOrders), new CoHooks.PlanHook(planning), new CoHooks.CycleHook(costing), new CoHooks.RunHook(costing, allocExt), new CoHooks.RepostHook(repost), new CoHooks.StatValuesHook(statKeys), new CoHooks.EstimateHook(costing), new CoHooks.CostRunHook(costing), new CoHooks.AbcHook(abc), new CoHooks.HierarchyHook(hierarchies),
                new QmHooks.PlanHook(quality), new QmHooks.LotHook(quality, calibration), new QmHooks.CalHook(calibration), new QmHooks.NcrHook(), new QmHooks.CertHook(certificates), new QmHooks.WarrantyHook(warranty), new QmHooks.VisionHook(vision), new QmHooks.SpcParamHook(spc), new QmHooks.SpcSampleHook(spc), new PpHooks.OrderHook(production), new PpHooks.PlannedOrderHook(p.config()),
                new PmHooks.EquipmentHook(maintenance, twins), new PmHooks.PlanHook(maintenance), new PmHooks.NotificationHook(maintenance), new PmHooks.OrderHook(maintenance), new PmHooks.StatInspectionHook(compliance), new PmHooks.SensorProfileHook(predictive), new PmHooks.SensorReadingHook(), new PmHooks.FuncLocHook(funcLocs), new PmHooks.StrategyHook(maintenance.planning()), new PmHooks.SensorAggHook(),
                new PsHooks.ProjectHook(projects, psAccess), new PsHooks.CostHook(projects, psAccess), new PsHooks.ProgressHook(evm, psAccess), new PsHooks.BillPlanHook(billingPlans, psAccess, psMilestones, new com.alphaxine.alphavyne.ps.internal.service.PsBillingCorrectionService(p.config(), lazyEngine(), p.clock())), new PsHooks.ChangeOrderHook(changeOrders, psAccess), new PsHooks.GateReviewHook(gates, psAccess), new PsHooks.NetworkHook(networks, psAccess), new PsHooks.MemberHook(psAccess, records), new PsHooks.PlanHook(psPlans, psAccess), new PsHooks.BudgetHook(psBudgets, psAccess), new PsHooks.TemplateHook(new com.alphaxine.alphavyne.ps.internal.service.TemplateRules()), new SdHooks.ProjectInvoiceHook(),
                new HcmHooks.Router(List.of(people, new StructureService(hcmCore, p.org()), onboarding, rewards, recruiting, performance, talent, learning, workforce, new OutboundService(hcmCore), nurture, punchClock, payroll, a1, b1Org, b1Time, b1Service, b1Talent, b1Privacy, new NurtureCampaignKind(hcmCore), new HrLetterKind(hcmCore)), hcmRules)));
        hooks.add(new com.alphaxine.alphavyne.platform.privacy.internal.PrivacyHooks(records, p.config(), p.clock()));
        hooks.add(new com.alphaxine.alphavyne.platform.privacy.internal.OpsDrillHook(records, p.config(), p.clock()));
        hooks.addAll(plmDepth.hooks());
        extendHooks(hooks);
        customFields = new com.alphaxine.alphavyne.crm.internal.service.CustomFieldService(records);
        engine = new DocEngineImpl(types, hooks, records, p.numbering(), p.links(), p.audit(), workflow, outbox, p.md(), p.org(), p.clock(), List.of(customFields));
        decisions = new ApprovalDecisionService(workflow, List.of(engine), p.audit(), p.clock());
        refs = new ReferenceService(types, records, engine, p.audit(), p.clock(), refValidators());
        purchasingFlows = new PurchasingFlows(engine, sourcing, sourcing, p.clock());
        sdFlows = new SdFlows(engine, p.clock());
        crm = new CrmFlows(engine, crmRules, sdFlows, receivables);
        crmA1Flows = new com.alphaxine.alphavyne.crm.internal.service.CrmA1Flows(crmA1, engine, crmRules, new com.alphaxine.alphavyne.sd.internal.service.ContractRenewals(records), sdFlows, p.config(), p.clock(), outbox, p.audit());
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
        for (var k : new com.alphaxine.alphavyne.fi.internal.config.FiA1ConfigKeys().keys()) if (k.defaultValue() != null) p.config().values.putIfAbsent(k.key(), k.defaultValue());
        p.config().values.put("fi.ap.payment_terms_days", 30L);
        p.config().values.put("fi.ar.payment_terms_days", 30L);
        for (var k : new PlmConfigKeys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new PpModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new PsModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.ps.internal.config.PsA1Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.co.internal.config.CoModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new HcmModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new QmConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig.Keys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new CrmConfigKeys().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.sd.internal.config.SdA1Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmA1Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.crm.internal.config.CrmA1Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        p.config().values.put(SdConfigKeys.REQUIRE_PRICE, true); p.config().values.put(SdConfigKeys.ALLOW_MANUAL, true); p.config().values.put(SdConfigKeys.ATP_BLOCK, false); p.config().values.put(SdConfigKeys.CREDIT_ENFORCE, true);
    }

    /** Subclasses (later modules) add their hooks before the engine is built. */
    protected void extendHooks(List<DocHook> hooks) {}

    /** The engine does not exist yet while the hooks are built: a proxy that looks it up on first use. */
    private com.alphaxine.alphavyne.platform.records.api.DocEngine lazyEngine() {
        return (com.alphaxine.alphavyne.platform.records.api.DocEngine) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {com.alphaxine.alphavyne.platform.records.api.DocEngine.class},
                (proxy, method, args) -> { try { return method.invoke(engine, args); } catch (java.lang.reflect.InvocationTargetException x) { throw x.getCause(); } });
    }

    /** Subclasses add the reference-data validators of their modules (the Spring context collects them as beans). */
    protected List<com.alphaxine.alphavyne.platform.records.api.RefValidator> refValidators() {
        // GST reference-data validators (A-1303) are always installed; they only constrain GST_* records
        return List.of(new com.alphaxine.alphavyne.fi.internal.service.GstValidators.Registration(p.records()), new com.alphaxine.alphavyne.fi.internal.service.GstValidators.Party(p.records(), p.md()),
                new com.alphaxine.alphavyne.fi.internal.service.GstValidators.HsnTax(p.records()), new com.alphaxine.alphavyne.fi.internal.service.GstValidators.PosRule(p.records()),
                new com.alphaxine.alphavyne.fi.internal.service.GstValidators.RcmRule(p.records()), new com.alphaxine.alphavyne.fi.internal.service.GstValidators.ItcRule(p.records()));
    }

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
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }

    public static ErpEnv inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        ErpEnv e = new ErpEnv(inMemoryParts(fi));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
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
