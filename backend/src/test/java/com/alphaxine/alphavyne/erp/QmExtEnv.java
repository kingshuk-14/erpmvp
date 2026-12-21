package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.qm.internal.service.QmExtFlows;
import com.alphaxine.alphavyne.qm.internal.service.QualityDashboardService;
import com.alphaxine.alphavyne.qm.internal.service.TfIdfDefectNlp;
import com.alphaxine.alphavyne.qm.internal.service.WarrantyAnalysisService;
import com.alphaxine.alphavyne.qm.internal.service.WarrantyService;
import com.alphaxine.alphavyne.qm.internal.service.QmExtHooks;
import com.alphaxine.alphavyne.qm.internal.service.SupplierClaimService;
import java.time.Clock;
import java.util.List;

/** ErpEnv plus the wave 9b quality services (sample-size tables, dynamic modification, supplier claims, results sheet, dashboard, worklist, certificate PDF, clustering), kept in one subclass so the shared ErpEnv stays untouched. */
public class QmExtEnv extends ErpEnv {
    public SupplierClaimService claims;
    public QmExtFlows ext;
    public QualityDashboardService dashboard;
    /** The warranty service with both clustering providers installed (STUB lexical, TFIDF statistical). */
    public WarrantyService warrantyBoth;
    public WarrantyAnalysisService warrantyAnalysis;

    public QmExtEnv(Parts p) {
        super(p);
        ext = new QmExtFlows(engine);
        dashboard = new QualityDashboardService(p.records(), p.config(), p.clock(), supplierQuality, capa, calibration, spc);
        warrantyBoth = new WarrantyService(p.records(), p.config(), p.clock(), List.of(new com.alphaxine.alphavyne.qm.internal.service.LexicalDefectNlp(), new TfIdfDefectNlp(p.config())), deliveryLookups);
        warrantyAnalysis = new WarrantyAnalysisService(p.records(), warrantyBoth);
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        claims = new SupplierClaimService(p.records(), p.clock());
        hooks.add(new QmExtHooks.SampleTableHook());
        hooks.add(new QmExtHooks.DynModHook());
        hooks.add(new QmExtHooks.SupClaimHook(claims));
    }

    public static QmExtEnv inMemory() { return inMemory(null); }

    public static QmExtEnv inMemory(Clock clock) {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        Parts base = inMemoryParts(fi);
        Parts parts = clock == null ? base : new Parts(clock, base.audit(), base.records(), base.numbering(), base.links(), base.md(), base.org(), base.posting(), base.subledger(), base.config());
        QmExtEnv e = new QmExtEnv(parts);
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        return e;
    }
}
