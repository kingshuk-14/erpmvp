package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.fi.api.EventPosting;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MmNumberRanges;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Hooks;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.sd.api.SdW3;
import com.alphaxine.alphavyne.sd.internal.service.SdW3Hooks;
import com.alphaxine.alphavyne.sd.internal.service.SdW3Service;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The in-memory ERP with the wave W3 services of CRM, Sales, Materials and Sourcing registered on top of {@link CommercialW2Env}. */
public class CommercialW3Env extends CommercialW2Env {
    public SdW3Service sdW3;
    public MmW3Service mmW3;
    public com.alphaxine.alphavyne.src.internal.service.SrcTechnicalMask techMask;
    public com.alphaxine.alphavyne.sd.internal.service.SdW3Billing sdBilling;
    public com.alphaxine.alphavyne.src.internal.service.SrcW3Service srcW3;
    public TestEvents events;

    /** A stand-in for Finance's event posting with a test mapping: only the events in {@code mapped} (per company) can be posted. */
    public static final class TestEvents implements EventPosting {
        public final java.util.Set<String> mapped = new java.util.LinkedHashSet<>();
        public final List<PostingRequest> posted = new ArrayList<>();
        public final List<ReversalRequest> reversed = new ArrayList<>();
        @Override public List<String> problems(PostingRequest r) {
            if (!mapped.contains(r.businessEvent())) return List.of("Business event " + r.businessEvent() + " has no posting template or account determination for company code " + r.companyCode());
            return List.of();
        }
        @Override public PostingResult post(PostingRequest r) {
            List<String> pr = problems(r);
            if (!pr.isEmpty()) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Conflict(String.join("; ", pr));
            posted.add(r);
            return new PostingResult(r.companyCode(), "EV" + posted.size(), posted.size(), "EV", "id" + posted.size(), r.postingDate(), "INR", List.of(), "");
        }
        @Override public PostingResult reverse(ReversalRequest r) { reversed.add(r); return new PostingResult(r.companyCode(), "RV" + reversed.size(), 0, "EV", "r", r.postingDate(), "INR", List.of(), ""); }
    }
    public Principal power3;   // power2 plus the permissions the W3 providers declare

    public CommercialW3Env(Parts p) {
        super(p);
        Set<String> all = new LinkedHashSet<>(power2.permissions());
        List<PermissionDef> extra = new ArrayList<>(SdW3.permissions());
        extra.addAll(MmW3.permissions());
        extra.addAll(SdW3.permissions());
        extra.addAll(com.alphaxine.alphavyne.sd.api.SdW3b.permissions());
        extra.addAll(com.alphaxine.alphavyne.src.api.SrcW3.permissions());
        extra.forEach(d -> all.add(d.code()));
        power3 = new Principal(user.userId(), user.username(), user.displayName(), all, user.scopes());
    }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        sdW3 = new SdW3Service(p.records(), p.config(), () -> this.engine, p.clock(), stock, List.of(new com.alphaxine.alphavyne.mm.internal.service.PurchaseSupply(p.records())), p.audit());
        salesOrders.setW3(sdW3);
        deliveries.setW3(sdW3);
        hooks.add(new SdW3Hooks.PackingHook(sdW3));
        hooks.add(new SdW3Hooks.SchedAgrHook(sdW3));
        events = new TestEvents();
        mmW3 = new MmW3Service(p.records(), p.config(), stock, List.of(events), p.clock(), p.audit(), p.posting());
        for (DocHook h : hooks) if (h instanceof MmHooks.PoHook ph) ph.setW3(mmW3);
        var srcB2 = new com.alphaxine.alphavyne.src.internal.service.SrcB2Service(srcKit.core());
        srcW3 = new com.alphaxine.alphavyne.src.internal.service.SrcW3Service(srcKit.core(), srcB2, outboxService, List.of(p.md()));
        sourcing.setW3(srcW3);
        sourcing.setB2(srcB2);
        techMask = new com.alphaxine.alphavyne.src.internal.service.SrcTechnicalMask(srcKit.core(), srcB2);
        for (DocHook h : hooks) if (h instanceof com.alphaxine.alphavyne.src.internal.service.SrcHooks.Router r) { r.setW3(srcW3); r.setB2(srcB2); }
        sdBilling = new com.alphaxine.alphavyne.sd.internal.service.SdW3Billing(p.records(), p.config(), new com.alphaxine.alphavyne.sd.internal.service.SdB2Billing(p.records(), p.config(), sdFlows, this.engine), List.of(events), p.clock());
        hooks.add(new com.alphaxine.alphavyne.sd.internal.service.SdW3Billing.DownPaymentHook(sdBilling));
        hooks.add(new MmW3Hooks.OutlineHook(mmW3));
        hooks.add(new MmW3Hooks.CatMoveHook(mmW3));
        hooks.add(new MmW3Hooks.RevalHook(mmW3));
        hooks.add(new MmW3Hooks.LandedHook(mmW3));
        hooks.add(new MmW3Hooks.GrirLoadHook(mmW3));
    }

    public static CommercialW3Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        CommercialW3Env e = new CommercialW3Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.engine.setRules(List.of(e.techMask, new MmNumberRanges(e.p.numbering(), e.p.config(), List.of()), new com.alphaxine.alphavyne.sd.internal.service.SdNumberRanges(e.p.numbering(), e.p.config(), List.of(), e.p.clock())));
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
