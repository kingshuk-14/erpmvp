package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;

/** The in-memory ERP with the gap wave 1 (A1 and B1 remainder) Finance, Controlling and Project System services registered. Built inside the parent's constructor like {@link B2Env}. */
public class W1Env extends B2Env {
    public com.alphaxine.alphavyne.fi.internal.service.PeriodStatusQueryImpl fiPeriods;
    public com.alphaxine.alphavyne.co.internal.service.CoCloseCheck coCloseCheck;
    public com.alphaxine.alphavyne.fi.internal.service.CloseService closeSvc;
    public com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService bankW1;
    public com.alphaxine.alphavyne.co.internal.service.CoAvailabilityService availability;
    public com.alphaxine.alphavyne.co.internal.service.CoMultiYearService multiYear;
    public com.alphaxine.alphavyne.fi.internal.service.ScheduledReportService scheduledReports;
    public final java.util.List<com.alphaxine.alphavyne.platform.mail.api.MailRequest> sentMail = new java.util.ArrayList<>();
    public boolean mailOn = true;
    public com.alphaxine.alphavyne.fi.internal.service.AccountGroupService accountGroups;
    public final java.util.Map<String, Boolean> employees = new java.util.LinkedHashMap<>();   // number -> active
    public com.alphaxine.alphavyne.fi.internal.service.JournalCopyService journalCopy;

    public W1Env(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        FiEnv fi = CURRENT.get();
        fiPeriods = new com.alphaxine.alphavyne.fi.internal.service.PeriodStatusQueryImpl(fi.store);
        coControls.followFi(fiPeriods);
        coCloseCheck = new com.alphaxine.alphavyne.co.internal.service.CoCloseCheck(p.records(), allocExt);
        closeSvc = new com.alphaxine.alphavyne.fi.internal.service.CloseService(p.records(), fi.ledger, fi.store, fi.subledger, fi.revaluation, fi.reports, fi.clock, null, List.of(coCloseCheck));
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiCloseHook(closeSvc));
        hooks.add(0, new com.alphaxine.alphavyne.ps.internal.service.PsW1Contracts.ContractHook(p.records(), p.config()));
        accountGroups = new com.alphaxine.alphavyne.fi.internal.service.AccountGroupService(p.records(), fi.store);
        journalCopy = new com.alphaxine.alphavyne.fi.internal.service.JournalCopyService(fi.store, p.config());
        bankW1 = new com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService(p.records(), p.config(), p.org(), fi.store);
        hooks.add(0, new com.alphaxine.alphavyne.fi.internal.service.FiBankHook(bankW1));
        var costCentreReports = new com.alphaxine.alphavyne.co.internal.service.CostCentreReportService(p.records(), ((ErpEnv) this).planning);
        multiYear = new com.alphaxine.alphavyne.co.internal.service.CoMultiYearService(p.records(), costCentreReports);
        availability = new com.alphaxine.alphavyne.co.internal.service.CoAvailabilityService(p.records(), p.config(), costCentreReports, internalOrders, new java.util.ArrayList<>());
        java.util.List<com.alphaxine.alphavyne.fi.api.ScheduledReportSource> sources = java.util.List.of(new com.alphaxine.alphavyne.fi.internal.service.FiScheduledReports.TrialBalance(fi.reports), new com.alphaxine.alphavyne.fi.internal.service.FiScheduledReports.PriorYearComparative(fi.reports), new com.alphaxine.alphavyne.fi.internal.service.FiScheduledReports.BudgetVsActual(fiB2, fi.store),
                new com.alphaxine.alphavyne.co.internal.service.CoScheduledReports.CostCentreActuals(coB2), new com.alphaxine.alphavyne.co.internal.service.CoScheduledReports.InternalOrders(coB2), new com.alphaxine.alphavyne.co.internal.service.CoScheduledReports.PlanLines(p.records(), ((ErpEnv) this).planning));
        com.alphaxine.alphavyne.platform.mail.api.MailApi mail = new com.alphaxine.alphavyne.platform.mail.api.MailApi() {
            public boolean enabled() { return mailOn; }
            public com.alphaxine.alphavyne.platform.mail.api.MailResult send(com.alphaxine.alphavyne.platform.mail.api.MailRequest r) {
                if (sentMail.stream().anyMatch(x -> !x.idempotencyKey().isEmpty() && x.idempotencyKey().equals(r.idempotencyKey()))) return new com.alphaxine.alphavyne.platform.mail.api.MailResult(1, "SENT", "dup", "already sent", false);
                sentMail.add(r); return new com.alphaxine.alphavyne.platform.mail.api.MailResult(sentMail.size(), "SENT", "m" + sentMail.size(), "", false);
            }
        };
        scheduledReports = new com.alphaxine.alphavyne.fi.internal.service.ScheduledReportService(sources, p.records(), p.config(), mail);
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new com.alphaxine.alphavyne.co.internal.service.CoW1Validators.CostRateValidator(p.config()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW1Validators.AccountControlValidator(CURRENT.get().store));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW1Validators.AccountGroupValidator());
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW1Contracts.ResourceValidator(p.records(), n -> java.util.Optional.ofNullable(employees.get(n)).map(a -> new com.alphaxine.alphavyne.fi.api.EmployeeDirectory.Employee(n, "Emp " + n, a, "1000", n))));
        v.add(new com.alphaxine.alphavyne.ps.internal.service.PsW1Validators.BudgetYearValidator(p.records(), p.config()));
        v.add(new com.alphaxine.alphavyne.fi.internal.service.FiW1Validators.ReportScheduleValidator(CURRENT.get().store, scheduledReports));
        return v;
    }

    public static W1Env inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        W1Env e = new W1Env(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        return e;
    }
}
