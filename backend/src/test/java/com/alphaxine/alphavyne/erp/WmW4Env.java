package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import com.alphaxine.alphavyne.wm.internal.config.WmW4Config;
import com.alphaxine.alphavyne.wm.internal.service.WmHooks;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Flows;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Reports;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Service;
import java.time.Instant;
import java.util.List;

/** {@link WmEnv} with the wave W4 Warehouse services registered; every switch of the wave starts off. */
public class WmW4Env extends WmEnv {
    public WmW4Service rules;
    public WmW4Flows flows;
    public WmW4Reports reports;

    protected WmW4Env(Parts p, MutableClock clock) {
        super(p, clock);
        for (var k : new WmW4Config().keys()) p.config().values.put(k.key(), k.defaultValue());
    }

    public static WmW4Env create() {
        com.alphaxine.alphavyne.fi.FiEnv fi = new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026);
        MutableClock clock = new MutableClock(Instant.parse("2026-11-20T09:00:00Z"));
        Parts base = inMemoryParts(fi);
        WmW4Env e = new WmW4Env(new Parts(clock, base.audit(), base.records(), base.numbering(), base.links(), base.md(), base.org(), base.posting(), base.subledger(), base.config()), clock);
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        rules = new WmW4Service(p.records(), p.config(), p.clock());
        warehouse.setW4(rules);
        flows = new WmW4Flows(warehouse, rules, p.records(), p.audit(), p.clock());
        reports = new WmW4Reports(p.records(), p.config(), warehouse, core, p.clock());
        for (DocHook h : hooks) {
            if (h instanceof WmHooks.BinHook x) x.setW4(rules);
            if (h instanceof WmHooks.TaskHook x) { x.setW4(rules); x.setFlows(flows); }
        }
        WmHooks.TransferReqHook tr = new WmHooks.TransferReqHook();
        tr.setW4(rules); tr.setFlows(flows);
        WmHooks.LoadingHook ld = new WmHooks.LoadingHook();
        ld.setW4(rules);
        hooks.add(tr); hooks.add(ld);
    }

    public void on(String key, Object v) { p.config().values.put(key, v); }
}
