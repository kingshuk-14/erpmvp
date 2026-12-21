package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.qm.internal.service.QmHooks;
import com.alphaxine.alphavyne.qm.internal.service.QmW4Flows;
import com.alphaxine.alphavyne.qm.internal.service.QmW4Service;
import com.alphaxine.alphavyne.qm.internal.service.QmW4Validators;
import java.util.ArrayList;
import java.util.List;

/** Gap wave 4 (PP and QM): QmExtEnv plus the wave 4 quality service, hooks and validators; the shared ErpEnv stays untouched. */
public class PpQmW4Env extends QmExtEnv {
    public QmW4Service w4;
    public QmW4Flows w4Flows;

    public PpQmW4Env(Parts p) {
        super(p);
        w4Flows = new QmW4Flows(lazyEngineOf(), quality, w4, p.numbering());
    }

    private com.alphaxine.alphavyne.platform.records.api.DocEngine lazyEngineOf() { return engine; }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        w4 = new QmW4Service(p.records(), p.config(), p.clock());
        hooks.removeIf(h -> h instanceof QmHooks.NcrHook);
        hooks.add(new QmHooks.NcrHook(w4));
        hooks.add(new QmHooks.DefectHook(w4));
        hooks.add(new QmHooks.NcrItemHook(w4));
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new QmW4Validators.MasterChar());
        v.add(new QmW4Validators.Catalog());
        v.add(new QmW4Validators.FamilyItem(p.records()));
        v.add(new com.alphaxine.alphavyne.pp.internal.service.PpW4Validators.MrpData(p.records()));
        v.add(new com.alphaxine.alphavyne.pp.internal.service.PpW4Validators.WcCapacity(p.records()));
        v.add(new com.alphaxine.alphavyne.pp.internal.service.PpW4Validators.ProdVersion());
        return v;
    }

    public static PpQmW4Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        PpQmW4Env e = new PpQmW4Env(inMemoryParts(fi));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        return e;
    }
}
