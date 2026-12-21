package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.internal.service.CrmA1Hooks;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.crm.internal.service.CrmHooks;
import com.alphaxine.alphavyne.crm.internal.service.CrmW1Service;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MmW1Service;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.internal.service.SdHooks;
import com.alphaxine.alphavyne.sd.internal.service.SdW1Service;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The in-memory ERP with the wave W1 services of CRM, Sales, Materials and Sourcing registered (built inside the parent's constructor like {@link B2Env}). */
public class CommercialW1Env extends B2Env {
    public CrmW1Service crmW1;
    public SdW1Service sdW1;
    public MmW1Service mmW1;
    public Principal power;   // the test user plus the permissions that providers (not document types) declare

    public CommercialW1Env(Parts p) {
        super(p);
        crm = new CrmFlows(engine, crmRules, sdFlows, receivables, p.md(), p.config());
        Set<String> all = new LinkedHashSet<>(user.permissions());
        List<PermissionDef> extra = new ArrayList<>(CrmW1.permissions());
        extra.addAll(SdW1.permissions());
        extra.addAll(new MmW1().permissions());
        extra.forEach(d -> all.add(d.code()));
        power = new Principal(user.userId(), user.username(), user.displayName(), all, user.scopes());
    }

    public Principal other(String name, String... permissions) { return new Principal("u-" + name, name, name, Set.of(permissions), user.scopes()); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        crmW1 = new CrmW1Service(p.records(), p.config(), () -> this.engine, p.clock(), outboxService, p.md());
        hooks.add(0, new CrmHooks.LeadHook(crmRules, crmA1, crmB1, crmB2, crmW1));
        hooks.add(0, new CrmHooks.OpportunityHook(crmRules, crmA1, crmB1, crmB2, crmW1));
        hooks.add(0, new CrmHooks.TicketHook(crmRules, crmA1, crmB2, crmW1));
        hooks.add(0, new CrmHooks.ContactHook(crmW1));
        hooks.add(0, new CrmHooks.ActivityHook(p.clock(), crmW1));
        hooks.add(0, new CrmA1Hooks.AccountHook(crmA1, crmW1));
        hooks.add(0, new CrmA1Hooks.QuoteHook(crmA1, crmW1));
        hooks.add(0, new CrmHooks.B2DocHook(crmB2, crmW1));
        hooks.add(new CrmHooks.W1DocHook(crmW1));
        sdW1 = new SdW1Service(p.records(), p.config(), () -> this.engine);
        hooks.add(0, new SdHooks.QuotationHook(salesOrders, sdA1, sdW1));
        hooks.add(0, new SdHooks.OrderHook(salesOrders, sdA1, sdW1));
        mmW1 = new MmW1Service(p.records(), p.config(), serviceAccrual);
        hooks.add(0, new MmHooks.PrHook(purchaseRules, mmB2, mmW1));
        hooks.add(0, new MmHooks.PoHook(purchaseRules, List.of(), mmB2, mmW1));
        hooks.add(0, new MmHooks.IvHook(invoices, mmW1));
    }

    /** For the PostgreSQL scenarios: the Finance services the parent wires from the thread's FiEnv are in-memory stand-ins; only the purchasing and sales parts run over the real stores. */
    public static CommercialW1Env over(Parts p) {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        return new CommercialW1Env(p);
    }

    public static CommercialW1Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        CommercialW1Env e = new CommercialW1Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
