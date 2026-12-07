package com.alphaxine.alphavyne.platform.numbering.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class NumberingServiceTest {
    private final TestEnv env = new TestEnv();
    private final NumberingService svc = env.numbering;

    private NumberingService.RangeRequest req(String key, String scope, Integer fy, String prefix, Integer pad, Long next, Long max) {
        return new NumberingService.RangeRequest(key, scope, fy, prefix, pad, next, max, null, "test", null);
    }

    @Test void seededDefaultsIssueFormattedNumbers() {
        assertEquals("BP00000001", svc.next("BUSINESS_PARTNER", "*", 0));
        assertEquals("BP00000002", svc.next("BUSINESS_PARTNER", "*", 0));
        assertEquals("MAT00000001", svc.next("MATERIAL", null, 0));
    }

    @Test void scopesAndFiscalYearsAreSeparateSequences() {
        svc.create(req("JOURNAL", "1000", 2026, "JV/26-27/", 6, null, null), "admin");
        svc.create(req("JOURNAL", "2000", 2026, "JV/26-27/", 6, null, null), "admin");
        svc.create(req("JOURNAL", "1000", 2027, "JV/27-28/", 6, null, null), "admin");
        assertEquals("JV/26-27/000001", svc.next("JOURNAL", "1000", 2026));
        assertEquals("JV/26-27/000002", svc.next("JOURNAL", "1000", 2026));
        assertEquals("JV/26-27/000001", svc.next("JOURNAL", "2000", 2026));
        assertEquals("JV/27-28/000001", svc.next("JOURNAL", "1000", 2027));
    }

    @Test void missingInactiveAndExhaustedRangesFailLoudly() {
        assertThrows(PlatformException.Invalid.class, () -> svc.next("NOPE", "*", 0));
        NumberRange r = svc.create(req("SMALL", "*", 0, "S", 2, 98L, 99L), "admin");
        assertEquals("S98", svc.next("SMALL", "*", 0));
        assertEquals("S99", svc.next("SMALL", "*", 0));
        assertThrows(PlatformException.Invalid.class, () -> svc.next("SMALL", "*", 0));
        svc.update(r.id(), new NumberingService.RangeRequest(null, null, null, null, null, null, null, false, null, null), "admin");
        assertThrows(PlatformException.Invalid.class, () -> svc.next("SMALL", "*", 0));
    }

    @Test void creationValidatesAndRejectsDuplicates() {
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> svc.create(req("bad key", "x y", 1999, "toolongprefix!!", 40, 0L, -1L), "admin"));
        assertTrue(e.errors().size() >= 5, e.errors().toString());
        assertThrows(PlatformException.Invalid.class, () -> svc.create(req("WIDE", "*", 0, "", 3, 1L, 99999L), "admin"));   // width too small for max
        svc.create(req("DUP", "*", 0, "D", 4, null, null), "admin");
        assertThrows(PlatformException.Conflict.class, () -> svc.create(req("DUP", "*", 0, "D", 4, null, null), "admin"));
    }

    @Test void numbersAreNeverReusedAndFormatIsFrozenOnceUsed() {
        NumberRange r = svc.list().stream().filter(x -> x.objectKey().equals("MATERIAL")).findFirst().orElseThrow();
        svc.next("MATERIAL", "*", 0);
        NumberRange used = svc.list().stream().filter(x -> x.id() == r.id()).findFirst().orElseThrow();
        assertThrows(PlatformException.Invalid.class, () -> svc.update(r.id(), req(null, null, null, null, null, 1L, null), "admin"));          // lowering
        assertThrows(PlatformException.Invalid.class, () -> svc.update(r.id(), req(null, null, null, "XX", null, null, null), "admin"));       // prefix after use
        assertThrows(PlatformException.Invalid.class, () -> svc.update(r.id(), req(null, null, null, null, 12, null, null), "admin"));         // width after use
        NumberRange raised = svc.update(r.id(), new NumberingService.RangeRequest(null, null, null, null, null, 500L, null, null, null, used.version()), "admin");
        assertEquals("MAT00000500", raised.example());
        assertEquals(1, env.audit.count("RANGE_UPDATED"));   // rejected changes leave no audit entry
    }

    @Test void staleVersionIsAConflict() {
        NumberRange r = svc.list().get(0);
        svc.update(r.id(), new NumberingService.RangeRequest(null, null, null, null, null, null, null, null, "first", r.version()), "a");
        assertThrows(PlatformException.Conflict.class, () -> svc.update(r.id(), new NumberingService.RangeRequest(null, null, null, null, null, null, null, null, "second", r.version()), "b"));
    }

    @Test void concurrentCallersGetUniqueGaplessNumbers() throws Exception {
        int threads = 8, per = 250;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<List<String>>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) fs.add(pool.submit(() -> {
            List<String> got = new ArrayList<>();
            for (int i = 0; i < per; i++) got.add(svc.next("BUSINESS_PARTNER", "*", 0));
            return got;
        }));
        Set<String> all = new HashSet<>();
        for (Future<List<String>> f : fs) all.addAll(f.get());
        pool.shutdown();
        assertEquals(threads * per, all.size());
        assertTrue(all.contains("BP00000001") && all.contains(String.format("BP%08d", threads * per)));
    }
}
