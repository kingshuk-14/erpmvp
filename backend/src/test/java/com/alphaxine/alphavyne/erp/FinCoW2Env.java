package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;

/** The in-memory ERP with the gap wave 2 Finance, Controlling and Project System services (worktree w57) registered. Built inside the parent's constructor like {@link W1Env}. */
public class FinCoW2Env extends W1Env {
    public com.alphaxine.alphavyne.ps.internal.service.PsW2Service psW2;
    public com.alphaxine.alphavyne.co.internal.service.CoW2Service coW2;
    public com.alphaxine.alphavyne.fi.internal.service.FiW2Service fiW2;
    public com.alphaxine.alphavyne.fi.internal.service.FiBankW2Service bankW2;
    public java.util.List<com.alphaxine.alphavyne.ps.api.ServiceEntryBooker> sesBookers;   // assigned in extendHooks: the parent constructor calls it before field initialisers would run
    public com.alphaxine.alphavyne.fi.internal.service.FiArW2Service arW2;

    public FinCoW2Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        sesBookers = new java.util.ArrayList<>();
        psW2 = new com.alphaxine.alphavyne.ps.internal.service.PsW2Service(p.records(), p.config(), costRates, new com.alphaxine.alphavyne.ps.internal.service.RateCardService(p.records()), projectBilling);
        fiW2 = new com.alphaxine.alphavyne.fi.internal.service.FiW2Service(CURRENT.get().store, p.records(), p.config(), CURRENT.get().ledger);
        bankW2 = new com.alphaxine.alphavyne.fi.internal.service.FiBankW2Service(CURRENT.get().store, CURRENT.get().ledger, p.records(), p.config());
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiBankHook(bankW1, bankW2));
        hooks.add(0, new com.alphaxine.alphavyne.ps.internal.service.PsSesHook(p.records(), p.config(), sesBookers));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiCustInvoiceHook(CURRENT.get().posting, p.org(), p.config(), p.clock()));
        arW2 = new com.alphaxine.alphavyne.fi.internal.service.FiArW2Service(CURRENT.get().subledger, cash, p.config(), p.org(), p.records(), CURRENT.get().store, CURRENT.get().ledger);
        coW2 = new com.alphaxine.alphavyne.co.internal.service.CoW2Service(p.records(), p.config(), ((ErpEnv) this).planning);
        hooks.add(0, new com.alphaxine.alphavyne.ps.internal.service.PsHooks.NetworkHook(networks, psAccess, p.config()));   // PS-006: the first hook of a kind serves it
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        com.alphaxine.alphavyne.fi.api.EmployeeDirectory dir = n -> java.util.Optional.ofNullable(employees.get(n)).map(a -> new com.alphaxine.alphavyne.fi.api.EmployeeDirectory.Employee(n, "Emp " + n, a, "1000", n));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.AssignmentValidator(p.records(), dir, p.config()));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.SlaValidator());
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.MaterialReqValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.OrderLinkValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.WbsDocumentValidator(p.records(), p.config()));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW2Validators.InterestRateValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.co.internal.service.CoW2Validators.SettlementRuleValidator(p.records(), p.org()));
        v.add(new com.alphaxine.alphavyne.co.internal.service.CoW2Validators.AreaValidator(p.records(), p.org()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW2Validators.ReportDefValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW2Validators.EclRateValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW2Validators.AssetCountValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW2Validators.BankPostingRuleValidator(bankW2));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW2Validators.FunctionalAreaValidator(p.records()));
        return v;
    }

    public static FinCoW2Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        FinCoW2Env e = new FinCoW2Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
