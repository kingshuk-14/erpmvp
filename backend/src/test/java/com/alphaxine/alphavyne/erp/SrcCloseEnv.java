package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.mm.internal.service.AwardHandoffHooks;
import com.alphaxine.alphavyne.mm.internal.service.AwardHandoffService;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.pm.internal.service.SupplierAssetFacts;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.src.internal.service.InsightService;
import java.util.List;

/** MmWave2Env plus the sourcing close-out services (award hand-off, supplier assets in the supplier 360), without touching the shared environments. */
public class SrcCloseEnv extends MmWave2Env {
    public final AwardHandoffService handoff;
    public final InsightService insight360;

    public SrcCloseEnv(Parts p) {
        super(p);
        handoff = new AwardHandoffService(engine, sourcing, sourcing, p.clock());
        insight360 = new InsightService(srcKit.core(), new ProcurementFactsService(p.records()), srcKit.performance(), List.of(new SupplierAssetFacts(p.records())));
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        hooks.add(new AwardHandoffHooks.PriceConditionHook());
    }

    public static SrcCloseEnv inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        SrcCloseEnv e = new SrcCloseEnv(ErpEnv.inMemoryParts(fi));
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        return e;
    }
}
