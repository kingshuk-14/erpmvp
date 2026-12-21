package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.internal.service.PsB2Hooks;
import com.alphaxine.alphavyne.ps.internal.service.PsB2Service;
import java.util.ArrayList;
import java.util.List;

/** The in-memory ERP with the wave B2 services registered (Project System status report, programme, versions; later Controlling, Finance, CRM and Sales). Built inside the parent's constructor like {@link B1Env}. */
public class B2Env extends B1Env {
    public PsB2Service psB2;
    public com.alphaxine.alphavyne.fi.internal.service.FiB2Service fiB2;
    public com.alphaxine.alphavyne.co.internal.service.CoB2Service coB2;
    public com.alphaxine.alphavyne.co.internal.service.CoApprovals coApprovals;
    public com.alphaxine.alphavyne.crm.internal.service.CrmB2Service crmB2;
    public java.util.List<com.alphaxine.alphavyne.co.api.ProfitabilitySource> paSources;   // set in extendHooks, which runs inside the parent's constructor

    public B2Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        psB2 = new PsB2Service(p.records(), p.config(), projects, forecast, dates, progress);
        hooks.add(new PsB2Hooks.VersionHook(psB2));
        fiB2 = new com.alphaxine.alphavyne.fi.internal.service.FiB2Service(CURRENT.get().store, CURRENT.get().subledger, p.records(), p.config());
        hooks.add(new com.alphaxine.alphavyne.fi.internal.service.FiB2Hooks.ChequeHook(fiB2));
        hooks.add(new com.alphaxine.alphavyne.fi.internal.service.FiB2Hooks.TemplateHook(fiB2));
        paSources = new java.util.ArrayList<>();
        coApprovals = new com.alphaxine.alphavyne.co.internal.service.CoApprovals(p.config());
        coB2 = new com.alphaxine.alphavyne.co.internal.service.CoB2Service(p.records(), p.config(), internalOrders, paSources, new com.alphaxine.alphavyne.fi.internal.service.ExpenseMovementService(CURRENT.get().reports, CURRENT.get().store), p.org());
        hooks.add(0, new com.alphaxine.alphavyne.co.internal.service.CoHooks.RunHook(((ErpEnv) this).costing, allocExt, coApprovals));   // first hook of a kind serves it
        hooks.add(0, new com.alphaxine.alphavyne.co.internal.service.CoHooks.EstimateHook(((ErpEnv) this).costing, coApprovals));
        hooks.add(0, new com.alphaxine.alphavyne.co.internal.service.CoHooks.OrderHook(internalOrders, coApprovals));
        crmB2 = new com.alphaxine.alphavyne.crm.internal.service.CrmB2Service(p.records(), p.config(), () -> this.engine, p.clock());
        hooks.add(0, new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.LeadHook(crmRules, crmA1, crmB1, crmB2));
        hooks.add(0, new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.OpportunityHook(crmRules, crmA1, crmB1, crmB2));
        hooks.add(0, new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.TicketHook(crmRules, crmA1, crmB2));
        hooks.add(new com.alphaxine.alphavyne.crm.internal.service.CrmHooks.B2DocHook(crmB2));
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.addAll(List.of(new com.alphaxine.alphavyne.fi.internal.service.FiB2Validators.BudgetValidator(CURRENT.get().store), new com.alphaxine.alphavyne.fi.internal.service.FiB2Validators.ChequeLotValidator(p.records())));
        return v;
    }

    public static B2Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        B2Env e = new B2Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
