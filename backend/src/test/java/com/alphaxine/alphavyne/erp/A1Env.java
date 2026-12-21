package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.AssetScheduleService;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.FiAssetHook;
import com.alphaxine.alphavyne.fi.internal.service.FiA1Validators;
import com.alphaxine.alphavyne.fi.internal.service.FiDeprunHook;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The in-memory ERP with the wave A1 Finance and Controlling additions registered: the asset hooks, the reference validators and the new services. Hooks and validators are created in the
 * overrides below, which run inside the parent's constructor, so the in-memory ledger store of the environment is handed over through a thread-local.
 */
public class A1Env extends SalesExtEnv {
    static final ThreadLocal<FiEnv> CURRENT = new ThreadLocal<>();
    public AssetService assets;
    public AssetScheduleService assetSchedule;
    public final List<Object> extra = new ArrayList<>();

    public A1Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        assets = new AssetService(p.records(), p.posting(), p.links(), p.org(), p.config());
        assetSchedule = new AssetScheduleService(p.records(), assets);
        hooks.add(new com.alphaxine.alphavyne.fi.internal.service.MasterChangeHook(new com.alphaxine.alphavyne.platform.records.api.ReferenceApi() {
            private com.alphaxine.alphavyne.platform.records.internal.ReferenceService r() { return A1Env.this.refs; }
            public com.alphaxine.alphavyne.platform.records.api.RefKind kind(String m, String k) { return r().kind(m, k); }
            public java.util.Optional<com.alphaxine.alphavyne.platform.common.records.Doc> find(String m, String k, String c) { return r().find(m, k, c); }
            public java.util.List<String> check(String m, String k, String c, java.util.Map<String, Object> f, boolean cr, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().check(m, k, c, f, cr, by, src); }
            public com.alphaxine.alphavyne.platform.common.records.Doc create(String m, String k, String c, java.util.Map<String, Object> f, boolean a, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().create(m, k, c, f, a, by, src); }
            public com.alphaxine.alphavyne.platform.common.records.Doc update(String m, String k, String c, java.util.Map<String, Object> f, Boolean a, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().update(m, k, c, f, a, by, src); }
        }));
        hooks.add(new com.alphaxine.alphavyne.fi.internal.service.FiJournalHook(new com.alphaxine.alphavyne.fi.internal.service.JournalRequestService(CURRENT.get().ledger, p.config(), CURRENT.get().org)));
        hooks.add(new FiAssetHook(assets));
        hooks.add(new FiDeprunHook(assets));
    }

    @Override
    protected List<RefValidator> refValidators() {
        FiEnv fi = CURRENT.get();
        List<RefValidator> v = new ArrayList<>(List.of(new FiA1Validators.PaymentTermValidator(p.config()), new FiA1Validators.VendorFiValidator(p.config(), p.md()),
                new FiA1Validators.CustomerFiValidator(p.config(), p.md(), fi.store), new FiA1Validators.ShipToValidator(p.config(), p.md()), new FiA1Validators.AccountAliasValidator(fi.store),
                new FiA1Validators.HouseBankValidator(p.config()), new FiA1Validators.BankAccountValidator(p.config(), fi.store, p.records(), p.org()), new FiA1Validators.BankMatchRuleValidator(), new FiA1Validators.AccrualTemplateValidator(fi.store),
                new com.alphaxine.alphavyne.co.internal.service.CoA1Validators.CostElementValidator(), new com.alphaxine.alphavyne.co.internal.service.CoA1Validators.ProfitCentreValidator(p.records()),
                new com.alphaxine.alphavyne.co.internal.service.CoA1Validators.ProfitCentreAssignmentValidator(p.records()), new com.alphaxine.alphavyne.co.internal.service.CoA1Validators.PeriodLockValidator(p.records()),
                new com.alphaxine.alphavyne.co.internal.service.CoA1Validators.CostCentreMasterValidator(), new com.alphaxine.alphavyne.fi.internal.service.LedgerDimRuleValidator(fi.store)));
        v.addAll(super.refValidators());
        return v;
    }

    public static A1Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        A1Env e = new A1Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }

    public com.alphaxine.alphavyne.co.internal.service.ReconciliationService recon() {
        return new com.alphaxine.alphavyne.co.internal.service.ReconciliationService(p.records(), new com.alphaxine.alphavyne.fi.internal.service.ExpenseMovementService(fiEnv.reports, fiEnv.store), p.config());
    }

    /** Posts a customer invoice straight to the ledger (Dr trade receivables with the customer, Cr services revenue): an open AR item for dunning and ageing tests. */
    public void customerInvoice(String customer, String date, long amount) {
        fiEnv.ledger.postFromModule(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "Invoice (test)", "INV-" + date + "-" + amount,
                List.of(new Draft.DraftLine("150100", amount, null, "inv").withPartner(customer), new Draft.DraftLine("410200", null, amount, "inv")), null), "test");
    }

    public void vendorInvoice(String vendor, String date, long amount) {
        fiEnv.ledger.postFromModule(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "Vendor invoice (test)", "VINV-" + date + "-" + amount,
                List.of(new Draft.DraftLine("550100", amount, null, "inv"), new Draft.DraftLine("220100", null, amount, "inv").withPartner(vendor)), null), "test");
    }

    /** Posts an ordinary two-account journal. */
    public void journal(String date, String debit, String credit, long amount) {
        fiEnv.ledger.postFromModule(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "Journal (test)", "J-" + date, List.of(new Draft.DraftLine(debit, amount, null, "j"), new Draft.DraftLine(credit, null, amount, "j")), null), "test");
    }
}
