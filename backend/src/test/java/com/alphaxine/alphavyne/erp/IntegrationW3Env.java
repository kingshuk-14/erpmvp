package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.app.FiAssetCapitalisation;
import com.alphaxine.alphavyne.app.FiEventPosting;
import com.alphaxine.alphavyne.app.MmInventoryRevaluation;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiAucService;
import com.alphaxine.alphavyne.fi.internal.service.FiW3AssetHooks;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Hooks;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Integration of gap wave W3: the Controlling and Project System environment with the REAL Finance assets under construction and the REAL Materials revaluation behind the cross-branch adapters of the application
 * package ({@link FiAssetCapitalisation}, {@link MmInventoryRevaluation}). Used by {@link IntegrationAssetCapitalisationW3Test} and {@link IntegrationInventoryRevaluationW3Test}.
 */
public class IntegrationW3Env extends CoPsW3Env {
    public FiAucService auc;
    public MmW3Service mmW3;

    public IntegrationW3Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        FiEnv fi = CURRENT.get();
        auc = new FiAucService(p.records(), fi.posting, p.config(), p.org(), p.numbering(), fi.links, p.clock());
        hooks.add(0, new FiW3AssetHooks.AucHook(auc));
        caps.add(0, new FiAssetCapitalisation(auc, p.records(), p.config()));
        mmW3 = new MmW3Service(p.records(), p.config(), stock, List.of(new FiEventPosting(fi.posting)), p.clock(), p.audit(), p.posting());
        hooks.add(0, new MmW3Hooks.RevalHook(mmW3));
        // the price change reads the REAL stock here (the parent uses a stub) and posts through the adapter
        priceService = new com.alphaxine.alphavyne.co.internal.service.CoPriceChangeService(p.records(), p.config(), stock, p.org(), revaluers, p.clock());
        hooks.add(0, new com.alphaxine.alphavyne.co.internal.service.CoW3Validators.PriceChangeHook(priceService));
        revaluers.add(0, new MmInventoryRevaluation(() -> this.engine, p.records(), p.config(), p.org(), p.links(), stock));
    }

    /** What the owner does with a migration once the revaluation event is decided (A-2231): an event with the two components Materials posts, no account mapped. */
    @SuppressWarnings("unchecked")
    public void defineRevaluationEvent(String code) {
        try {
            var f1 = fiEnv.detStore.getClass().getDeclaredField("eventDescriptions"); f1.setAccessible(true);
            var f2 = fiEnv.detStore.getClass().getDeclaredField("eventLines"); f2.setAccessible(true);
            ((Map<String, String>) f1.get(fiEnv.detStore)).put(code, "Revaluation of stock (test event)");
            ((Map<String, List<PostingEvent.EventLine>>) f2.get(fiEnv.detStore)).put(code, new ArrayList<>(List.of(
                    new PostingEvent.EventLine(1, "D", "STOCK_VALUE", "REVAL_UP", null, true), new PostingEvent.EventLine(2, "C", "REVAL_GAIN", "REVAL_UP", null, true),
                    new PostingEvent.EventLine(3, "D", "REVAL_LOSS", "REVAL_DOWN", null, true), new PostingEvent.EventLine(4, "C", "STOCK_VALUE", "REVAL_DOWN", null, true))));
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    public void rule(String event, String key, String account) {
        fiEnv.determination.createRule(new DeterminationService.RuleRequest(event, key, "*", "*", "*", "*", "*", account, "test"), "test");
    }

    public static IntegrationW3Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        IntegrationW3Env e = new IntegrationW3Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
