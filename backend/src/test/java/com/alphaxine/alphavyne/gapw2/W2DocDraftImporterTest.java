package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.gapw1.W1ImportersTest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.DocDraftImporter;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-075 DOC_DRAFT: any document header as a draft, with the kind's own create permission and the engine's rules. */
public class W2DocDraftImporterTest {
    @Test void createsDraftsThroughTheEngineWithTheKindsPermission() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var imp = new DocDraftImporter(e.engine);
        Principal may = new Principal("u1", "loader", "Loader", Set.of("hcm.candidate.create", "hcm.candidate.read"), Map.of("COMPANY_CODE", Set.of("*")));
        Principal mayNot = new Principal("u2", "other", "Other", Set.of(), Map.of());
        ImportRow ok = W1ImportersTest.row(1, "module", "hcm", "kind", "CANDIDATE", "key", "L-1", "values", "name=Demo Person (demo);email=demo@example.invalid;source=OTHER");
        ImportRow missing = W1ImportersTest.row(2, "module", "hcm", "kind", "CANDIDATE", "key", "L-2", "values", "email=x@example.invalid");
        ImportRow badField = W1ImportersTest.row(3, "module", "hcm", "kind", "CANDIDATE", "key", "L-3", "values", "nope=1");
        ImportRow badKind = W1ImportersTest.row(4, "module", "hcm", "kind", "NOSUCH", "key", "L-4", "values", "");
        ImportRow dup = W1ImportersTest.row(5, "module", "hcm", "kind", "CANDIDATE", "key", "L-1", "values", "name=Again;email=again@example.invalid;source=OTHER");
        imp.validate(W1ImportersTest.cx(may), List.of(ok, missing, badField, badKind, dup));
        assertTrue(ok.ok(), String.valueOf(ok.errors()));
        assertFalse(missing.ok() || badField.ok() || badKind.ok() || dup.ok());
        ImportRow denied = W1ImportersTest.row(6, "module", "hcm", "kind", "CANDIDATE", "key", "L-6", "values", "name=x;email=y@example.invalid;source=OTHER");
        imp.validate(W1ImportersTest.cx(mayNot), List.of(denied));
        assertFalse(denied.ok(), "the kind's create permission is required");
        imp.commit(W1ImportersTest.cx(may), List.of(ok));
        assertTrue(ok.ref().startsWith("hcm.CANDIDATE."));
        String number = ok.ref().substring("hcm.CANDIDATE.".length());
        assertEquals("Demo Person (demo)", e.engine.get("hcm", "CANDIDATE", number, e.user).data().get("name"));
        assertThrows(PlatformException.class, () -> imp.rollback(W1ImportersTest.cx(may), List.of()));
    }
}
