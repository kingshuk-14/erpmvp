package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.co.internal.service.ActivityPriceService;
import com.alphaxine.alphavyne.co.internal.service.CoB1Validators;
import com.alphaxine.alphavyne.co.internal.service.CoHooks;
import com.alphaxine.alphavyne.co.internal.service.CoReportsB1Service;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.internal.service.ActivityAllocationService;
import com.alphaxine.alphavyne.ps.internal.service.ForecastService;
import com.alphaxine.alphavyne.ps.internal.service.ProgressMeasureService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectDatesService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectPeriodService;
import com.alphaxine.alphavyne.ps.internal.service.PsHooks;
import java.util.ArrayList;
import java.util.List;

/** The in-memory ERP with the wave B1 services registered (Project System forecast, dates, progress, allocation, period; Controlling activity prices and reports). Built inside the parent's constructor like {@link RevEnv}. */
public class B1Env extends RevEnv {
    public ActivityPriceService activityPrices;
    public CoReportsB1Service coReports;
    public ForecastService forecast;
    public ProjectDatesService dates;
    public ProgressMeasureService progress;
    public ActivityAllocationService allocation;
    public ProjectPeriodService period;
    public com.alphaxine.alphavyne.crm.internal.service.CrmB1Service crmB1;
    public com.alphaxine.alphavyne.fi.internal.service.EntryChangeHook entryChange;

    public B1Env(Parts p) {
        super(p);
        sdTriggers.add(new com.alphaxine.alphavyne.sd.internal.service.SdMarginTrigger(p.config(), this.costing, costRates, p.org(), p.clock()));   // costing exists only after the parent's constructor
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        LabourHoursApi hoursApi = (prefix, from, to) -> entries.stream().filter(e -> (prefix == null || prefix.isBlank() || e.activity().startsWith(prefix)) && (from == null || !e.date().isBefore(from)) && (to == null || !e.date().isAfter(to))).toList();
        activityPrices = new ActivityPriceService(p.records(), p.numbering(), p.org());
        coReports = new CoReportsB1Service(p.records(), p.config());
        forecast = new ForecastService(p.records());
        dates = new ProjectDatesService(p.records(), p.config(), p.clock());
        progress = new ProgressMeasureService(p.records(), hoursApi, p.config());
        allocation = new ActivityAllocationService(p.records(), projects, p.numbering(), activityPrices, ((ErpEnv) this).costing, p.config());
        period = new ProjectPeriodService(p.records(), p.config(), new com.alphaxine.alphavyne.ps.internal.service.LabourCostService(p.records(), hoursApi, costRates, projects, p.numbering(), p.config(), p.audit()), p.clock());
        entryChange = new com.alphaxine.alphavyne.fi.internal.service.EntryChangeHook(p.config(), p.records(), CURRENT.get().store);
        hooks.add(entryChange);
        crmB1 = new com.alphaxine.alphavyne.crm.internal.service.CrmB1Service(p.records(), p.config(), () -> this.engine);
        hooks.add(0, new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.LeadHook(crmRules, crmA1, crmB1));   // first hook of a kind serves it
        hooks.add(0, new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.OpportunityHook(crmRules, crmA1, crmB1));
        hooks.add(new com.alphaxine.alphavyne.fi.internal.service.CollectionsHook(p.config(), CURRENT.get().store));
        hooks.add(new PsHooks.ForecastHook(forecast));
        hooks.add(new PsHooks.PartnerHook(p.records()));
        hooks.add(new PsHooks.AllocHook(allocation));
        hooks.add(new PsHooks.PeriodRunHook(period));
        hooks.add(new CoHooks.ActualHook(((ErpEnv) this).costing, internalOrders, coReports));   // only its visible() is used: the first hook of the kind serves the rest
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.addAll(List.of(new CoB1Validators.ActivityTypeValidator(p.records()), new CoB1Validators.CeGroupValidator(), new CoB1Validators.ReportDefValidator(),
                new com.alphaxine.alphavyne.fi.internal.service.PostingControlValidators.PeriodRuleValidator(), new com.alphaxine.alphavyne.fi.internal.service.PostingControlValidators.ReconAccountValidator(CURRENT.get().store),
                new com.alphaxine.alphavyne.fi.internal.service.PostingControlValidators.FieldStatusValidator(CURRENT.get().store), new com.alphaxine.alphavyne.fi.internal.service.PostingControlValidators.LimitValidator(), new com.alphaxine.alphavyne.fi.internal.service.PostingControlValidators.ReversalReasonValidator()));
        return v;
    }

    public static B1Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        B1Env e = new B1Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
