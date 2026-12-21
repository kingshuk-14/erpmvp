package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.internal.service.BillingRunService;
import com.alphaxine.alphavyne.ps.internal.service.PsHooks;
import com.alphaxine.alphavyne.ps.internal.service.RateCardService;
import com.alphaxine.alphavyne.ps.internal.service.ResultsAnalysisService;
import com.alphaxine.alphavyne.ps.internal.service.RevenueContractService;
import com.alphaxine.alphavyne.ps.internal.service.RevenueReportService;
import com.alphaxine.alphavyne.ps.internal.service.ServicePlanService;
import com.alphaxine.alphavyne.sd.internal.service.MemoRequestService;
import com.alphaxine.alphavyne.sd.internal.service.RevenueBookedService;
import com.alphaxine.alphavyne.sd.internal.service.SdExtHooks;
import com.alphaxine.alphavyne.sd.internal.service.ServiceBillingService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The in-memory ERP with the wave A2 revenue and billing services (A-1301) registered. The hours HCM publishes are a list the test fills. Services are built in {@link #extendHooks}, which runs inside the parent's constructor. */
public class RevEnv extends A1Env {
    public List<LabourHoursApi.Entry> entries;
    public ServiceBillingService svc;
    public RevenueBookedService booked;
    public RateCardService rates;
    public BillingRunService runs;
    public ResultsAnalysisService ra;
    public RevenueReportService reports;

    public RevEnv(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        entries = new ArrayList<>();
        LabourHoursApi hours = (prefix, from, to) -> entries.stream().filter(e -> (prefix == null || prefix.isBlank() || e.activity().startsWith(prefix)) && (from == null || !e.date().isBefore(from)) && (to == null || !e.date().isAfter(to))).toList();
        CostRateApi cost = (company, grade, on) -> costRates.rate(company, grade, on);
        svc = new ServiceBillingService(p.records(), p.posting(), p.numbering(), p.config(), p.clock());
        booked = new RevenueBookedService(p.records());
        rates = new RateCardService(p.records());
        runs = new BillingRunService(p.records(), hours, rates, cost, svc, p.config());
        ra = new ResultsAnalysisService(p.records(), hours, booked, p.posting(), p.config());
        reports = new RevenueReportService(p.records(), hours, runs, svc, ra, booked);
        hooks.add(new SdExtHooks.ServiceInvoiceHook(svc));
        hooks.add(new SdExtHooks.MemoRequestHook(new MemoRequestService(p.records(), p.posting(), p.config())));
        hooks.add(new PsHooks.ServicePlanHook(new ServicePlanService(p.records())));
        hooks.add(new PsHooks.BillingRunHook(runs, p.config()));
        hooks.add(new PsHooks.RevenueContractHook(new RevenueContractService(p.records())));
        hooks.add(new PsHooks.ResultsAnalysisHook(ra));
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new RateCardService.Validator(p.records()));
        return v;
    }

    public static RevEnv inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        RevEnv e = new RevEnv(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }

    /** Maps the keys of the recognition events to accounts of the demo chart (the CA does this in a real company). */
    public void mapRecognitionAccounts() {
        String[][] r = {{"RA_CONTRACT_ASSET", "CONTRACT_ASSET", "150300"}, {"RA_CONTRACT_ASSET", "REVENUE", "410200"}, {"RA_CONTRACT_LIABILITY", "REVENUE", "410200"}, {"RA_CONTRACT_LIABILITY", "CONTRACT_LIABILITY", "240100"},
                {"RA_DEFERRED_REVENUE", "REVENUE", "410200"}, {"RA_DEFERRED_REVENUE", "DEFERRED_REVENUE", "230800"}, {"RA_WIP", "CONTRACT_WIP", "140300"}, {"RA_WIP", "CONTRACT_COST_DEFERRAL", "550400"},
                {"SALES_DEBIT_MEMO", "AR_RECON", "150100"}, {"SALES_DEBIT_MEMO", "REVENUE", "410100"}, {"SALES_DEBIT_MEMO", "OUTPUT_TAX", "230100"}};
        for (String[] x : r) fiEnv.determination.createRule(new com.alphaxine.alphavyne.fi.internal.service.DeterminationService.RuleRequest(x[0], x[1], "*", "*", "*", "*", "*", x[2], "test"), "test");
    }

    public Map<String, Object> hdr(Object... kv) { return ErpEnv.m(kv); }

    public Doc act(String module, String kind, Doc d, String action, Map<String, Object> params) { return engine.transition(module, kind, d.number(), action, params, user); }

    public static LabourHoursApi.Entry h(String emp, String date, String activity, long hours, String grade, Boolean billable) { return new LabourHoursApi.Entry(emp, LocalDate.parse(date), activity, hours * 1000, "TS-" + emp + "-" + date, grade, billable); }
}
