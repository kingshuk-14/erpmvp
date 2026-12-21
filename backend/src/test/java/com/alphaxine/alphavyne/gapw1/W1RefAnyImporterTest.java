package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.RefAnyImporter;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-075 REF_ANY: any reference kind through one importer, with the kind's own permission. */
public class W1RefAnyImporterTest {
    @Test void loadsAnyKindWithItsOwnPermission() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var imp = new RefAnyImporter(e.refs);
        Principal may = new Principal("u1", "loader", "Loader", Set.of("hcm.holiday.update"), Map.of()), mayNot = new Principal("u2", "other", "Other", Set.of(), Map.of());
        ImportRow ok = W1ImportersTest.row(1, "module", "hcm", "kind", "HOLIDAY", "code", "DEMO-H1", "values", "name=Demo day;date=2026-12-25;optional=true");
        ImportRow badField = W1ImportersTest.row(2, "module", "hcm", "kind", "HOLIDAY", "code", "DEMO-H2", "values", "nope=1");
        ImportRow badKind = W1ImportersTest.row(3, "module", "hcm", "kind", "NOSUCH", "code", "X1", "values", "");
        ImportRow badBool = W1ImportersTest.row(4, "module", "hcm", "kind", "HOLIDAY", "code", "DEMO-H3", "values", "name=x;date=2026-12-26;optional=maybe");
        imp.validate(W1ImportersTest.cx(may), List.of(ok, badField, badKind, badBool));
        assertTrue(ok.ok());
        assertFalse(badField.ok() || badKind.ok() || badBool.ok());
        ImportRow denied = W1ImportersTest.row(5, "module", "hcm", "kind", "HOLIDAY", "code", "DEMO-H4", "values", "name=x;date=2026-12-27");
        imp.validate(W1ImportersTest.cx(mayNot), List.of(denied));
        assertFalse(denied.ok(), "the kind's own update permission is required");
        imp.commit(W1ImportersTest.cx(may), List.of(ok));
        assertEquals("hcm.HOLIDAY.DEMO-H1", ok.ref());
        assertTrue(e.refs.find("hcm", "HOLIDAY", "DEMO-H1").isPresent());
        ImportRow dup = W1ImportersTest.row(6, "module", "hcm", "kind", "HOLIDAY", "code", "DEMO-H1", "values", "name=x;date=2026-12-25");
        imp.validate(W1ImportersTest.cx(may), List.of(dup));
        assertFalse(dup.ok(), "adds only");
        imp.rollback(W1ImportersTest.cx(may), List.of(new CommittedRow(1, "DEMO-H1", ok.ref(), Map.of())));
        assertEquals("INACTIVE", e.refs.find("hcm", "HOLIDAY", "DEMO-H1").orElseThrow().status());
    }
}
