package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.fi.internal.config.FiA2PayConfigKeys;
import com.alphaxine.alphavyne.fi.internal.service.ApInvoiceHook;
import com.alphaxine.alphavyne.fi.internal.service.ExpenseClaimHook;
import com.alphaxine.alphavyne.fi.internal.service.MsmeVendorValidator;
import com.alphaxine.alphavyne.fi.internal.service.VendorBankService;
import com.alphaxine.alphavyne.fi.internal.service.VendorPaymentHook;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The in-memory ERP with the wave A2 payables hooks and validators registered (every switch at its default, off). */
public class A2PayEnv extends A1Env {
    /** Employees known to the fake HR directory; filled by tests. */
    public static final class Staff implements EmployeeDirectory {
        public final Map<String, Employee> byNumber = new LinkedHashMap<>();
        @Override public Optional<Employee> find(String n) { return Optional.ofNullable(byNumber.get(n)); }
    }

    public Staff staff;
    public com.alphaxine.alphavyne.fi.internal.service.ApReportService reports;

    public A2PayEnv(Parts p) { super(p); }

    @Override
    protected void extendHooks(List<DocHook> hooks) {
        super.extendHooks(hooks);
        staff = new Staff();
        FiEnv fi = CURRENT.get();
        hooks.add(new ApInvoiceHook(payControls, p.posting(), p.subledger(), p.records(), p.org(), p.config(), tdsPayable, p.numbering(), p.clock()));
        hooks.add(new VendorBankService.ChangeHook(new com.alphaxine.alphavyne.platform.records.api.ReferenceApi() {
            private com.alphaxine.alphavyne.platform.records.internal.ReferenceService r() { return A2PayEnv.this.refs; }
            public com.alphaxine.alphavyne.platform.records.api.RefKind kind(String m, String k) { return r().kind(m, k); }
            public java.util.Optional<com.alphaxine.alphavyne.platform.common.records.Doc> find(String m, String k, String c) { return r().find(m, k, c); }
            public java.util.List<String> check(String m, String k, String c, java.util.Map<String, Object> f, boolean cr, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().check(m, k, c, f, cr, by, src); }
            public com.alphaxine.alphavyne.platform.common.records.Doc create(String m, String k, String c, java.util.Map<String, Object> f, boolean a, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().create(m, k, c, f, a, by, src); }
            public com.alphaxine.alphavyne.platform.common.records.Doc update(String m, String k, String c, java.util.Map<String, Object> f, Boolean a, com.alphaxine.alphavyne.platform.security.Principal by, String src) { return r().update(m, k, c, f, a, by, src); }
        }, p.config(), p.clock()));
        hooks.add(new VendorPaymentHook(payControls, p.posting(), p.subledger(), tdsPayable, p.org(), p.clock()));
        hooks.add(new ExpenseClaimHook(payControls, p.posting(), p.records(), p.org(), p.config(), List.of(staff), p.clock()));
    }

    @Override
    protected List<RefValidator> refValidators() {
        List<RefValidator> v = new ArrayList<>(super.refValidators());
        v.add(new VendorBankService.Validator(p.config(), p.md()));
        v.add(new MsmeVendorValidator(p.config(), p.records()));
        return v;
    }

    public static A2PayEnv inMemory() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        CURRENT.set(fi);
        A2PayEnv e = new A2PayEnv(ErpEnv.inMemoryParts(fi));
        e.fiEnv = fi;
        e.ledgerHead = () -> { var h = fi.store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        e.ledgerBalance = a -> fi.reports.trialBalance("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(a)).mapToLong(r -> r.debit() - r.credit()).sum();
        e.ledgerChain = () -> fi.store.entries("1000").stream().map(x -> x.number() + "|" + x.hash() + "|" + x.totalDebit()).toList();
        e.ledgerNet = () -> fi.store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        for (var k : new FiA2PayConfigKeys().keys()) if (k.defaultValue() != null) e.p.config().values.putIfAbsent(k.key(), k.defaultValue());
        e.reports = new com.alphaxine.alphavyne.fi.internal.service.ApReportService(e.p.subledger(), e.payControls, e.termsService, e.p.config(), e.p.records());
        return e;
    }
}
