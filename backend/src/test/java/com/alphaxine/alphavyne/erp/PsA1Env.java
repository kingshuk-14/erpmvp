package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectReportService;
import com.alphaxine.alphavyne.ps.internal.service.PsHooks;
import java.util.List;

/** ErpEnv plus the Wave A1 Project System services that need the ledger lookups (reconciliation runs) and the report service. */
public class PsA1Env extends ErpEnv {
    private static final ThreadLocal<FiEnv> FI = new ThreadLocal<>();
    public FiEnv fiEnv;
    public PsA1Env(Parts p) {
        super(p);
        psReports = new ProjectReportService(p.records(), p.config(), psAvc, psPlans, labourCost);
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        psRecon = new LedgerReconciliationService(p.records(), projects, new com.alphaxine.alphavyne.fi.internal.service.PostingLookupImpl(FI.get().detStore, FI.get().store), new com.alphaxine.alphavyne.mm.internal.service.CostObjectIssuesImpl(p.records()));
        hooks.add(new PsHooks.ReconHook(psRecon, psAccess));
    }

    public static PsA1Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        FI.set(fi);
        PsA1Env e = new PsA1Env(inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        return e;
    }
}
