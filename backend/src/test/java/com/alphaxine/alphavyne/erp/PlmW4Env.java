package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.plm.internal.config.PlmW4Config;
import com.alphaxine.alphavyne.plm.internal.service.PlmHooks;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Flows;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Reports;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Service;
import java.util.List;

/** The in-memory ERP with the wave W4 Product Lifecycle services registered on top of {@link ErpEnv}; every switch of the wave starts off. */
public class PlmW4Env extends ErpEnv {
    public PlmW4Service w4;
    public PlmW4Reports reports;
    public PlmW4Flows w4flows;

    public PlmW4Env(Parts p) {
        super(p);
        for (var k : new PlmW4Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        reports = new PlmW4Reports(p.records(), w4, p.clock());
        w4flows = new PlmW4Flows(engine, p.config());
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        w4 = new PlmW4Service(p.records(), p.config(), p.clock());
        plm.setW4(w4);
        for (DocHook h : hooks) if (h instanceof PlmHooks.DocumentHook x) x.setW4(w4);
        PlmHooks.DocLinkHook link = new PlmHooks.DocLinkHook();
        link.setW4(w4);
        hooks.add(link);
    }

    public void on(String key, Object v) { p.config().values.put(key, v); }

    public static PlmW4Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        PlmW4Env e = new PlmW4Env(ErpEnv.inMemoryParts(fi));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
