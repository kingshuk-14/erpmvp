package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.pm.internal.config.PmW4Config;
import com.alphaxine.alphavyne.pm.internal.service.PmHooks;
import com.alphaxine.alphavyne.pm.internal.service.PmW4Flows;
import com.alphaxine.alphavyne.pm.internal.service.PmW4Reports;
import com.alphaxine.alphavyne.pm.internal.service.PmW4Service;
import java.util.List;

/** The in-memory ERP with the wave W4 Plant Maintenance services registered on top of {@link ErpEnv}; every switch of the wave starts off. */
public class PmW4Env extends ErpEnv {
    public PmW4Service w4;
    public PmW4Reports reports;
    public PmW4Flows w4flows;

    public PmW4Env(Parts p) {
        super(p);
        for (var k : new PmW4Config().keys()) p.config().values.put(k.key(), k.defaultValue());
        reports = new PmW4Reports(p.records(), p.config(), maintenance, p.clock());
        w4flows = new PmW4Flows(engine, p.clock());
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        w4 = new PmW4Service(p.records(), p.config(), maintenance, p.clock(), p.numbering(), p.audit());
        for (DocHook h : hooks) {
            if (h instanceof PmHooks.EquipmentHook x) x.setW4(w4);
            if (h instanceof PmHooks.PlanHook x) x.setW4(w4);
            if (h instanceof PmHooks.NotificationHook x) x.setW4(w4);
            if (h instanceof PmHooks.OrderHook x) x.setW4(w4);
        }
        hooks.add(new PmHooks.TaskListHook(w4));
        hooks.add(new PmHooks.EquipBomHook(w4));
        hooks.add(new PmHooks.MeasPointHook(w4));
        hooks.add(new PmHooks.MeasDocHook(w4));
    }

    public void on(String key, Object v) { p.config().values.put(key, v); }

    public static PmW4Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        PmW4Env e = new PmW4Env(ErpEnv.inMemoryParts(fi));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
