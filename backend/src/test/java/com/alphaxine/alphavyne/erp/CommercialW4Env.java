package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.sd.internal.service.SdW4Output;
import com.alphaxine.alphavyne.sd.internal.service.SdW4Service;
import java.util.List;

/** The in-memory ERP with the wave W4 services of Sales, Materials, CRM and Sourcing registered on top of {@link CommercialW3Env}. */
public class CommercialW4Env extends CommercialW3Env {
    public SdW4Service sdW4;
    public SdW4Output sdOut;
    public com.alphaxine.alphavyne.crm.internal.service.CrmW4Service crmW4;
    public com.alphaxine.alphavyne.mm.internal.service.MmW4Service mmW4;

    public CommercialW4Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        sdW4 = new SdW4Service(p.records(), p.config());
        salesOrders.setW4(sdW4);
        deliveries.setW4(sdW4);
        billing.setW4(sdW4);
        mmW4 = new com.alphaxine.alphavyne.mm.internal.service.MmW4Service(p.records(), p.config(), stock, List.of(events), () -> this.engine, p.clock());
        com.alphaxine.alphavyne.platform.mail.api.MailApi mail4 = new com.alphaxine.alphavyne.platform.mail.api.MailApi() {
            public boolean enabled() { return true; }
            public com.alphaxine.alphavyne.platform.mail.api.MailResult send(com.alphaxine.alphavyne.platform.mail.api.MailRequest r) {
                if (mailFails) return new com.alphaxine.alphavyne.platform.mail.api.MailResult(0, com.alphaxine.alphavyne.platform.mail.api.MailResult.FAILED, null, "provider refused", true);
                sentMail.add(r);
                return new com.alphaxine.alphavyne.platform.mail.api.MailResult(sentMail.size(), com.alphaxine.alphavyne.platform.mail.api.MailResult.SENT, "m" + sentMail.size(), "", false);
            }
        };
        crmW4 = new com.alphaxine.alphavyne.crm.internal.service.CrmW4Service(p.records(), p.config(), mail4, p.md(), p.audit(), p.clock());
        sdOut = new SdW4Output(p.records(), p.config(), p.md(), sdW3);
    }

    @Override
    protected List<com.alphaxine.alphavyne.platform.records.api.RefValidator> refValidators() {
        List<com.alphaxine.alphavyne.platform.records.api.RefValidator> v = new java.util.ArrayList<>(super.refValidators());
        v.add(new com.alphaxine.alphavyne.mm.internal.service.MmW4Rules.MaterialExtValidator(p.records(), p.config()));
        return v;
    }

    public static CommercialW4Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        CommercialW4Env e = new CommercialW4Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.engine.setRules(List.of(new com.alphaxine.alphavyne.mm.internal.service.MmW4Rules.SesServices(e.p.records(), e.p.config()), e.techMask, new com.alphaxine.alphavyne.mm.internal.service.MmNumberRanges(e.p.numbering(), e.p.config(), List.of()), new com.alphaxine.alphavyne.sd.internal.service.SdNumberRanges(e.p.numbering(), e.p.config(), List.of(), e.p.clock())));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
