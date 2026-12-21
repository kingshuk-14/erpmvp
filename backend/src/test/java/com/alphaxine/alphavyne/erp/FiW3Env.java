package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.NonLeadingLedgerApi;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The in-memory ERP with the gap wave 3 Finance services (worktree w60) registered, on top of the wave 2 environment. Built inside the parent's constructor like {@link FinCoW2Env}. */
public class FiW3Env extends FinCoW2Env {
    public com.alphaxine.alphavyne.fi.internal.service.FiAssetAreaService areas;
    public com.alphaxine.alphavyne.fi.internal.service.FiAucService auc;
    public com.alphaxine.alphavyne.fi.internal.service.FiAssetLifecycleService lifecycle;
    public com.alphaxine.alphavyne.fi.internal.service.FiTaxBlockService taxBlock;
    public com.alphaxine.alphavyne.fi.internal.service.FiLeaseService lease;
    public java.util.List<NonLeadingLedgerApi> nlApis;
    public com.alphaxine.alphavyne.fi.internal.service.NonLeadingLedgerService nl;
    public com.alphaxine.alphavyne.fi.internal.service.FiTranslationService translation;
    public com.alphaxine.alphavyne.fi.internal.service.FiPayFileService payfile;
    public com.alphaxine.alphavyne.fi.internal.service.FiStatutoryService statutory;
    public com.alphaxine.alphavyne.fi.internal.service.FiW3ArService ar3;
    public com.alphaxine.alphavyne.fi.internal.service.FiCrossCompanyService cross;
    public com.alphaxine.alphavyne.fi.internal.service.FiDisclosureService disclosure;
    public final java.util.List<com.alphaxine.alphavyne.platform.mail.api.MailRequest> sentMail = new java.util.ArrayList<>();
    public com.alphaxine.alphavyne.fi.internal.service.FiMailService mail3;
    public com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService va3;

    public FiW3Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        FiEnv fi = CURRENT.get();
        nlApis = new ArrayList<>();
        nl = new com.alphaxine.alphavyne.fi.internal.service.NonLeadingLedgerService(p.records(), fi.posting, p.config(), fi.store, p.clock());
        nlApis.add(nl);
        payfile = new com.alphaxine.alphavyne.fi.internal.service.FiPayFileService(p.records(), p.config(), p.clock());
        ar3 = new com.alphaxine.alphavyne.fi.internal.service.FiW3ArService(fi.posting, fi.subledger, p.config());
        cross = new com.alphaxine.alphavyne.fi.internal.service.FiCrossCompanyService(p.records(), fi.ledger, fi.store, p.config());
        va3 = new com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService(p.records(), p.config(), p.org(), p.clock());
        mail3 = new com.alphaxine.alphavyne.fi.internal.service.FiMailService(p.records(), p.config(), new com.alphaxine.alphavyne.platform.mail.api.MailApi() {
            @Override public boolean enabled() { return true; }
            @Override public com.alphaxine.alphavyne.platform.mail.api.MailResult send(com.alphaxine.alphavyne.platform.mail.api.MailRequest r) { sentMail.add(r); return new com.alphaxine.alphavyne.platform.mail.api.MailResult(1, "SENT", "m1", "", false); }
        });
        disclosure = new com.alphaxine.alphavyne.fi.internal.service.FiDisclosureService(p.records(), p.config(), fi.store, p.clock());
        statutory = new com.alphaxine.alphavyne.fi.internal.service.FiStatutoryService(p.records(), p.config(), fi.store, p.clock());
        translation = new com.alphaxine.alphavyne.fi.internal.service.FiTranslationService(fi.store, p.config(), fi.masterData, fi.masterData);
        areas = new com.alphaxine.alphavyne.fi.internal.service.FiAssetAreaService(p.records(), p.config(), fi.posting, p.org(), nlApis, p.clock());
        auc = new com.alphaxine.alphavyne.fi.internal.service.FiAucService(p.records(), fi.posting, p.config(), p.org(), p.numbering(), fi.links, p.clock());
        lifecycle = new com.alphaxine.alphavyne.fi.internal.service.FiAssetLifecycleService(p.records(), fi.posting, p.config(), p.org(), fi.links, p.clock());
        taxBlock = new com.alphaxine.alphavyne.fi.internal.service.FiTaxBlockService(p.records(), p.config(), fi.store, p.clock());
        lease = new com.alphaxine.alphavyne.fi.internal.service.FiLeaseService(p.records(), fi.posting, p.config(), p.org(), p.numbering(), fi.links, p.clock());
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.LedgerAdjHook(nl));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.CrossCompanyHook(cross));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.AdvanceHook(ar3));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.NettingHook(ar3));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.PayrollHook(ar3));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.AreaRunHook(areas));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.AucHook(auc));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.RetireHook(lifecycle));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.ImpairHook(lifecycle));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks.LeaseHook(lease));
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.DepAreaValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.DepRuleValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.AssetAreaValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.TaxBlockValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.TaxBlockYearValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3AssetValidators.LeaseRateValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.LedgerValidator(p.records()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.PrincipleValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.PayFileFormatValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.StatRuleValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.AccountCurrencyValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.ElimRuleValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.RegisterValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.EquityComponentValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.IcClearingValidator());
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW3LedgerValidators.LedgerGroupValidator(p.records()));
        return v;
    }

    public static FiW3Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        FiW3Env e = new FiW3Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }

    // ---- helpers for the tests --------------------------------------------------------------------------------------------------

    public void on(String key) { p.config().values.put(key, true); }

    public void rule(String event, String key, String account, String materialGroup) {
        fiEnv.determination.createRule(new DeterminationService.RuleRequest(event, key, "*", materialGroup == null ? "*" : materialGroup, "*", "*", "*", account, "test"), "test");
    }

    public Doc ref(String kind, String code, Map<String, Object> fields) { return refs.create("fi", kind, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change(code, true, fields), user); }

    public Doc doc(String kind, Map<String, Object> header) { return engine.create("fi", kind, header, null, user); }

    public Doc act(String kind, String number, String action, Map<String, Object> params) { return engine.transition("fi", kind, number, action, params, user); }

    public Doc find(String kind, String number) { return p.records().of("fi").find(kind, number).orElseThrow(); }

    public Doc assets_(String number) { return find(com.alphaxine.alphavyne.fi.api.FiDocTypes.ASSET, number); }

    public void run(String period, String postingDate) {
        Doc r = doc(com.alphaxine.alphavyne.fi.api.FiDocTypes.DEPRUN, m("companyCode", "1000", "period", period, "postingDate", postingDate));
        act(com.alphaxine.alphavyne.fi.api.FiDocTypes.DEPRUN, r.number(), "post", Map.of());
    }

}
