package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.QualityFacts;
import org.springframework.stereotype.Component;

/** The sourcing services that sit next to {@link SourcingService}, in one place for the document hooks, the controllers and the copilot tools. */
@Component
public class SrcKit {
    private final SrcCore core;
    private final QuestionnaireService questionnaires;
    private final OnboardingService onboarding;
    private final AuctionService auctions;
    private final ContractService contracts;
    private final SupplierPerformanceService performance;
    private final InsightService insight;
    private final PortalAccountService accounts;

    public SrcKit(SrcCore core, QuestionnaireService questionnaires, OnboardingService onboarding, AuctionService auctions, ContractService contracts, SupplierPerformanceService performance, InsightService insight,
                  PortalAccountService accounts) {
        this.core = core;
        this.questionnaires = questionnaires;
        this.onboarding = onboarding;
        this.auctions = auctions;
        this.contracts = contracts;
        this.performance = performance;
        this.insight = insight;
        this.accounts = accounts;
    }

    /** The same object graph Spring builds, for the unit and database tests. */
    public static SrcKit build(SrcCore core, ProcurementFacts procurement, QualityFacts quality, LimitedAccounts logins) { return build(core, procurement, quality, logins, java.util.List.of()); }

    public static SrcKit build(SrcCore core, ProcurementFacts procurement, QualityFacts quality, LimitedAccounts logins, java.util.List<com.alphaxine.alphavyne.src.api.AssetFacts> assets) {
        QuestionnaireService q = new QuestionnaireService(core);
        OnboardingService onb = new OnboardingService(core);
        SupplierPerformanceService perf = new SupplierPerformanceService(core, procurement, quality);
        return new SrcKit(core, q, onb, new AuctionService(core, onb), new ContractService(core), perf, new InsightService(core, procurement, perf, assets), new PortalAccountService(core, logins));
    }

    public SrcCore core() { return core; }
    public QuestionnaireService questionnaires() { return questionnaires; }
    public OnboardingService onboarding() { return onboarding; }
    public AuctionService auctions() { return auctions; }
    public ContractService contracts() { return contracts; }
    public SupplierPerformanceService performance() { return performance; }
    public InsightService insight() { return insight; }
    public PortalAccountService accounts() { return accounts; }
}
