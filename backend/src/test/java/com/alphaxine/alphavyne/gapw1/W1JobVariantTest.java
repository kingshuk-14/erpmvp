package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.cluster.api.JobControl;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.jobs.JobParameters;
import com.alphaxine.alphavyne.platform.ops.internal.JobVariantService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-062/105 (mechanism): job parameter variants, visible to a job only during an administrator's run. */
public class W1JobVariantTest {
    @Test void variantsAreSavedAndOnlyVisibleDuringTheirRun() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        List<String> seen = new ArrayList<>();
        JobControl control = new JobControl() {
            public List<JobInfo> jobs() { return List.of(new JobInfo("demo-job", 60, false)); }
            public String runNow(String name) { seen.add(JobParameters.get("batch", "default")); return "RAN"; }
        };
        var svc = new JobVariantService(e.p.records(), control, e.p.audit(), e.p.clock());
        Principal admin = new Principal("u1", "admin", "Admin", Set.of(), Map.of());
        svc.save("demo-job", "small", Map.of("batch", "10"), admin);
        svc.save("demo-job", "small", Map.of("batch", "20"), admin);
        assertEquals(1, svc.variants("demo-job").size(), "saving again replaces");
        assertEquals("RAN", svc.runWith("demo-job", "small", admin));
        assertEquals(List.of("20"), seen);
        assertEquals("default", JobParameters.get("batch", "default"), "cleared after the run");
        assertThrows(PlatformException.Invalid.class, () -> svc.save("demo-job", "bad name!", Map.of(), admin));
        assertThrows(PlatformException.Invalid.class, () -> svc.save("demo-job", "ok", Map.of("1bad", "x"), admin));
        assertThrows(PlatformException.NotFound.class, () -> svc.save("nope", "ok", Map.of(), admin));
        svc.delete("demo-job", "small", admin);
        assertThrows(PlatformException.NotFound.class, () -> svc.runWith("demo-job", "small", admin), "a removed variant cannot run");
        assertTrue(true);
    }
}
