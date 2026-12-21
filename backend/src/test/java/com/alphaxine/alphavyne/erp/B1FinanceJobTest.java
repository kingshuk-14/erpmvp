package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.AccrualEngine;
import com.alphaxine.alphavyne.fi.internal.service.FiA1Validators;
import com.alphaxine.alphavyne.fi.internal.service.FiB1Jobs;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Wave B1 scheduled accrual job (FI-154): three opt-ins, one run per period, other companies unaffected. */
class B1FinanceJobTest {
    @Test void theJobPostsTheDueTemplatesOnceAndOnlyWhenEverySwitchIsOn() {
        FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
        AccrualEngine engine = new AccrualEngine(parts.records(), fi.ledger, fi.store, fi.reports, parts.config(), fi.clock);
        ErpEnv e = new ErpEnv(parts) {
            @Override protected void extendHooks(List<DocHook> hooks) {}
            @Override protected List<RefValidator> refValidators() { return new ArrayList<>(List.of(new FiA1Validators.AccrualTemplateValidator(fi.store))); }
        };
        e.refs.create("fi", FiDocTypes.ACCRUAL_TEMPLATE, new Change("RENT", true, m("name", "Rent", "kind", "ACCRUAL", "debitAccount", "550100", "creditAccount", "240100", "amount", 10_000L, "autoReverse", "NO")), e.user);
        FiB1Jobs job = new FiB1Jobs(engine, fi.store, parts.config(), fi.clock);
        assertNotNull(job.startupProblem(), "the engine is off: the scheduler refuses to start the job");
        assertTrue(job.runOnce().isEmpty());
        parts.config().values.put(FiA1.CFG_ACCRUAL_ENGINE, true);
        assertNull(job.startupProblem());
        assertTrue(job.runOnce().isEmpty(), "the company has not opted in");
        long n0 = fi.store.entries("1000").size();
        parts.config().values.put(FiB1.CFG_JOB_ACCRUALS, true);
        assertEquals(List.of("1000 2026-11: 1 posted"), job.runOnce());
        assertEquals(n0 + 1, fi.store.entries("1000").size());
        assertEquals(List.of("1000 2026-11: 0 posted"), job.runOnce(), "the second run posts nothing");
        assertEquals(n0 + 1, fi.store.entries("1000").size());
    }
}
