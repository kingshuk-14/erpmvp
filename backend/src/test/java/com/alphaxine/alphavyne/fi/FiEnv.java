package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.service.RevaluationService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.service.YearEndService;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryDocumentLinkStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMasterDataStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Wires the real Finance services over in-memory stores: no Spring, no database. */
public class FiEnv {
    /** Fake org directory: company code -> local currency. */
    public static final class FakeOrg implements OrgDirectory {
        public final Map<String, String> companies = new LinkedHashMap<>();
        @Override public boolean companyCodeExists(String code) { return companies.containsKey(code); }
        @Override public Optional<String> companyCurrency(String code) { return Optional.ofNullable(companies.get(code)); }
        @Override public boolean plantExists(String code) { return true; }
    }

    public final Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
    public final RecordingAudit audit = new RecordingAudit();
    public final InMemoryMasterDataStore mdStore = new InMemoryMasterDataStore();
    public final MasterDataService masterData = new MasterDataService(mdStore, new NumberingService(new InMemoryNumberRangeStore(), audit), audit, clock);
    public final FakeOrg org = new FakeOrg();
    public final InMemoryLedgerStore store = new InMemoryLedgerStore();
    public final InMemorySubledgerStore subStore = new InMemorySubledgerStore();
    public final InMemoryDeterminationStore detStore = new InMemoryDeterminationStore();
    public final InMemoryDocumentLinkStore linkStore = new InMemoryDocumentLinkStore();
    public final DocumentLinkService links = new DocumentLinkService(linkStore, clock);
    public final FxConverter fx = new FxConverter(masterData, masterData);
    /** The ledger dimension policy the ledger and the posting engine consult: OFF (nothing, as before wave A2) until a test installs the real service. */
    public static final class SwitchPolicy implements com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionPolicy {
        public volatile com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionPolicy delegate = OFF;
        @Override public boolean enabled(String c) { return delegate.enabled(c); }
        @Override public com.alphaxine.alphavyne.fi.internal.domain.Draft prepare(com.alphaxine.alphavyne.fi.internal.domain.Company co, com.alphaxine.alphavyne.fi.internal.domain.Draft d, Map<String, com.alphaxine.alphavyne.fi.internal.domain.Account> a, List<String> errors) { return delegate.prepare(co, d, a, errors); }
        @Override public Inheritance inheritance(String c, Map<String, com.alphaxine.alphavyne.fi.internal.domain.Account> a) { return delegate.inheritance(c, a); }
    }
    public final SwitchPolicy dimPolicy = new SwitchPolicy();
    /** The posting controls the ledger consults (wave B1): OFF until a test installs the real service. */
    public static final class SwitchControls implements com.alphaxine.alphavyne.fi.internal.service.PostingControlPolicy {
        public volatile com.alphaxine.alphavyne.fi.internal.service.PostingControlPolicy delegate = OFF;
        @Override public void checkDraft(com.alphaxine.alphavyne.fi.internal.domain.Company co, com.alphaxine.alphavyne.fi.internal.domain.Draft d, com.alphaxine.alphavyne.fi.internal.service.DraftValidator.Kind k, Map<String, com.alphaxine.alphavyne.fi.internal.domain.Account> a, String u, List<String> e) { delegate.checkDraft(co, d, k, a, u, e); }
        @Override public void checkLines(com.alphaxine.alphavyne.fi.internal.domain.Company co, com.alphaxine.alphavyne.fi.internal.domain.Draft d, com.alphaxine.alphavyne.fi.internal.service.DraftValidator.Kind k, List<com.alphaxine.alphavyne.fi.internal.domain.JournalLine> l, Map<String, com.alphaxine.alphavyne.fi.internal.domain.Account> a, String u, List<String> e) { delegate.checkLines(co, d, k, l, a, u, e); }
    }
    public final SwitchControls controls = new SwitchControls();
    public final LedgerService ledger = new LedgerService(store, subStore, fx, masterData, clock, com.alphaxine.alphavyne.fi.internal.service.GoLiveGate.OPEN, dimPolicy, controls);
    public final ReportService reports = new ReportService(store);
    public final CompanyService companies = new CompanyService(store, ledger, org, masterData);
    public final DeterminationService determination = new DeterminationService(detStore, store, audit, clock);
    public final PostingService posting = new PostingService(detStore, determination, ledger, store, links, clock, dimPolicy);
    public final SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, determination);
    public final YearEndService yearEnd = new YearEndService(store, ledger, clock);
    public final RevaluationService revaluation = new RevaluationService(store, subStore, detStore, determination, ledger, fx, clock);

    /** Default chart + starter rules loaded, no company yet. */
    public FiEnv() {
        ledger.bootstrapIfEmpty();
        determination.seedDefaultsIfEmpty("system");
    }

    /** Org company code in {@code currency}, Finance enabled, fiscal year starting April {@code fy}. */
    public FiEnv company(String code, String currency, String groupCurrency, int fy) {
        org.companies.put(code, currency);
        companies.enable(new CompanyService.EnableRequest(code, groupCurrency, null, fy, null, null), "test");
        return this;
    }

    public FiEnv rate(String from, String to, String date, String rate) {
        masterData.createRate(new MasterDataService.RateRequest(from, to, null, LocalDate.parse(date), new BigDecimal(rate)), "test");
        return this;
    }

    public String partner(String role) {
        return masterData.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", role + " Co", null, "IN", null, null, null, null, List.of(role), null, null), "test").number();
    }
}
