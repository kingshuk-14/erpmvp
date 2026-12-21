package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.crm.internal.service.CrmHooks;
import com.alphaxine.alphavyne.crm.internal.service.CrmW2Hooks;
import com.alphaxine.alphavyne.crm.internal.service.CrmW2Service;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdW2;
import com.alphaxine.alphavyne.sd.internal.service.SdW2Hooks;
import com.alphaxine.alphavyne.sd.internal.service.SdW2Service;
import com.alphaxine.alphavyne.sd.internal.service.ServiceBillingService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The in-memory ERP with the wave W2 services of CRM, Sales, Materials and Sourcing registered on top of {@link CommercialW1Env}. */
public class CommercialW2Env extends CommercialW1Env {
    public CrmW2Service crmW2;
    public SdW2Service sdW2;
    public com.alphaxine.alphavyne.mm.internal.service.MmW2Service mmW2;
    public com.alphaxine.alphavyne.src.internal.service.SrcW2Service srcW2;
    public ServiceBillingService svcBilling;
    public List<MailRequest> sentMail;
    public boolean mailFails;
    public Principal power2;   // power plus the permissions the W2 providers declare

    public CommercialW2Env(Parts p) {
        super(p);
        Set<String> all = new LinkedHashSet<>(power.permissions());
        List<PermissionDef> extra = new ArrayList<>(CrmW2.permissions());
        extra.addAll(SdW2.permissions());
        extra.forEach(d -> all.add(d.code()));
        power2 = new Principal(user.userId(), user.username(), user.displayName(), all, user.scopes());
    }

    @Override
    protected List<com.alphaxine.alphavyne.platform.records.api.RefValidator> refValidators() {
        List<com.alphaxine.alphavyne.platform.records.api.RefValidator> v = new ArrayList<>(super.refValidators());
        var vt = new com.alphaxine.alphavyne.mm.internal.service.MmW2Validators.VendorTaxValidator(p.config(), PAN_CHECK);
        vt.setStores(p.records());
        v.add(vt);
        return v;
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        sentMail = new ArrayList<>();
        MailApi mail = new MailApi() {
            public boolean enabled() { return true; }
            public MailResult send(MailRequest r) {
                if (mailFails) return new MailResult(0, MailResult.FAILED, null, "provider refused", true);
                if (sentMail.stream().anyMatch(x -> !x.idempotencyKey().isEmpty() && x.idempotencyKey().equals(r.idempotencyKey()))) return new MailResult(1, MailResult.SENT, "dup", "already sent", false);
                sentMail.add(r);
                return new MailResult(sentMail.size(), MailResult.SENT, "m" + sentMail.size(), "", false);
            }
        };
        svcBilling = new ServiceBillingService(p.records(), p.posting(), p.numbering(), p.config(), p.clock());
        crmW2 = new CrmW2Service(p.records(), p.config(), () -> this.engine, p.clock(), outboxService, p.md(), mail, svcBilling, p.audit());
        hooks.add(0, new CrmHooks.LeadHook(crmRules, crmA1, crmB1, crmB2, crmW1, crmW2));
        hooks.add(0, new CrmHooks.ContactHook(crmW1, crmW2));
        hooks.add(new CrmW2Hooks.TimeHook(crmW2));
        hooks.add(new CrmW2Hooks.GroupHook(crmW2));
        hooks.add(new CrmW2Hooks.MailingHook(crmW2));
        sdW2 = new SdW2Service(p.records(), p.config(), () -> this.engine, p.clock(), p.audit());
        hooks.add(new SdW2Hooks.CreditCaseHook(sdW2));
        hooks.add(new SdW2Hooks.CommissionHook(sdW2));
        hooks.add(new SdW2Hooks.RebateHook(sdW2));
        hooks.add(new SdW2Hooks.RealisationHook(sdW2));
        hooks.add(new SdW2Hooks.ScheduleHook(sdW2));
        mmW2 = new com.alphaxine.alphavyne.mm.internal.service.MmW2Service(p.records(), p.config(), stock, p.md(), () -> this.engine);
        for (DocHook h : hooks) if (h instanceof com.alphaxine.alphavyne.mm.internal.service.MmHooks.PoHook ph) ph.setW2(mmW2); else if (h instanceof com.alphaxine.alphavyne.mm.internal.service.MmHooks.SetupHook sh) sh.setW2(mmW2);
        hooks.add(new com.alphaxine.alphavyne.mm.internal.service.MmW2Hooks.BatchHook(mmW2));
        hooks.add(new com.alphaxine.alphavyne.mm.internal.service.MmW2Hooks.ScheduleHook(mmW2));
        hooks.add(new com.alphaxine.alphavyne.mm.internal.service.MmW2Hooks.CountHook(mmW2));
        var creator = new com.alphaxine.alphavyne.mm.internal.service.GuidedRequisitionCreator(() -> this.engine, p.config(), p.clock());
        srcW2 = new com.alphaxine.alphavyne.src.internal.service.SrcW2Service(p.records(), p.config(), creator, p.clock());
        for (DocHook h : hooks) if (h instanceof com.alphaxine.alphavyne.src.internal.service.SrcHooks.Router r) r.setW2(srcW2);
    }

    public static CommercialW2Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        CommercialW2Env e = new CommercialW2Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
