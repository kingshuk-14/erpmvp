package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.internal.UserImporter;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeImporter;
import com.alphaxine.alphavyne.platform.records.KitEnv;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalChainImporter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PLATFORM-075: users, number ranges and approval chains through the same services as the screens. */
public class W1ImportersTest {
    public static ImportContext cx(Principal p) {
        return new ImportContext() {
            @Override public Principal user() { return p; }
            @Override public long batchId() { return 1; }
            @Override public boolean dryRun() { return false; }
            @Override public Optional<String> resolve(String importer, String legacyKey) { return Optional.empty(); }
        };
    }

    public static ImportRow row(int n, String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return new ImportRow(n, m);
    }

    @Test void usersAreAddedWithRolesScopesAndMustChangeTheirPassword() {
        TestEnv env = new TestEnv();
        env.admin();
        env.iam.createRole("BUYER", "Buyer", "", "admin");
        UserImporter imp = new UserImporter(env.iam, env.iamStore);
        ImportRow ok = row(1, "username", "a.sharma", "displayName", "Anita", "password", "First-Password-123", "roles", "BUYER", "companyCodes", "1000");
        ImportRow admin = row(2, "username", "b.root", "displayName", "B", "password", "First-Password-123", "roles", "ADMIN");
        ImportRow nosuch = row(3, "username", "c.x", "displayName", "C", "password", "First-Password-123", "roles", "NOPE");
        ImportRow dup = row(4, "username", "admin", "displayName", "D", "password", "First-Password-123");
        imp.validate(cx(null), List.of(ok, admin, nosuch, dup));
        assertTrue(ok.ok());
        assertFalse(admin.ok() || nosuch.ok() || dup.ok());
        imp.commit(cx(env.authenticate(env.iam.login("admin", TestEnv.PW).token())), List.of(ok));
        assertEquals("a.sharma", ok.ref());
        String id = env.iamStore.userByUsername("a.sharma").orElseThrow().id();
        assertEquals(java.util.Set.of("BUYER"), env.iamStore.userRoles(id));
        assertTrue(env.iam.passwordChangeRequired(id));
    }

    @Test void numberRangesAreAddedAndExistingOnesRejected() {
        TestEnv env = new TestEnv();
        NumberRangeImporter imp = new NumberRangeImporter(env.numbering);
        ImportRow a = row(1, "objectKey", "LEGACY_DOC", "scope", "*", "fiscalYear", "0", "prefix", "L-", "padLength", "6", "nextValue", "5000", "maxValue", "999999");
        ImportRow bad = row(2, "objectKey", "LEGACY_DOC2", "padLength", "x");
        imp.validate(cx(null), List.of(a, bad));
        assertTrue(a.ok());
        assertFalse(bad.ok());
        imp.commit(cx(KitEnv.user("u")), List.of(a));
        assertEquals("L-005000", env.numbering.next("LEGACY_DOC", "*", 0));
        ImportRow again = row(3, "objectKey", "LEGACY_DOC", "scope", "*", "fiscalYear", "0");
        imp.validate(cx(null), List.of(again));
        assertFalse(again.ok());
    }

    @Test void approvalChainsAreCreatedFromTheStepText() {
        KitEnv k = new KitEnv();
        ApprovalChainImporter imp = new ApprovalChainImporter(k.workflow);
        ImportRow a = row(1, "docType", "tst.ORDER", "company", "1000", "currency", "INR", "minAmount", "0", "maxAmount", "100000", "steps", "1:workflow.approval.level1;2:workflow.approval.level2");
        ImportRow bad = row(2, "docType", "tst.ORDER", "steps", "level1");
        imp.validate(cx(null), List.of(a, bad));
        assertTrue(a.ok());
        assertFalse(bad.ok());
        imp.commit(cx(KitEnv.user("admin")), List.of(a));
        assertEquals(1, k.workflow.chains().size());
    }
}
