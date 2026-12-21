package com.alphaxine.alphavyne.gapa1;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.iam.internal.IamConfigKeys;
import com.alphaxine.alphavyne.platform.iam.internal.IamIndicator;
import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator.Severity;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryIamStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** PLATFORM-121/067: locked accounts reach the System page with thresholds from configuration. */
public class IamIndicatorTest {
    @Test void lockedAccountsRaiseTheIndicatorByConfiguredThresholds() {
        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        InMemoryIamStore store = new InMemoryIamStore();
        P2pEnv.FakeConfig cfg = new P2pEnv.FakeConfig();
        for (var k : new IamConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        IamIndicator ind = new IamIndicator(store, cfg, clock);
        assertEquals(Severity.OK, ind.indicators().get(0).severity(), "nobody locked");
        for (int i = 0; i < 5; i++) store.insertUser(new IamStore.User("u" + i, "user" + i, "User " + i, null, null, "LOCAL", true, 5, now.plusSeconds(600), now));
        store.insertUser(new IamStore.User("old", "old", "Old lock", null, null, "LOCAL", true, 5, now.minusSeconds(600), now));
        store.insertUser(new IamStore.User("off", "off", "Switched off", null, null, "LOCAL", false, 5, now.plusSeconds(600), now));
        store.insertUser(new IamStore.User("typo", "typo", "Typo", null, null, "LOCAL", true, 2, null, now));
        var out = ind.indicators();
        assertEquals(5L, out.get(0).value(), "only active accounts whose lock has not expired");
        assertEquals(Severity.CRITICAL, out.get(0).severity(), "iam.alerts.locked_users_critical = 5");
        assertEquals(1L + 1L, out.get(1).value(), "failed sign-ins on accounts that are not locked (the expired lock counts, the switched-off one does not)");
        cfg.values.put(IamConfigKeys.LOCKED_CRITICAL, 0L);
        assertEquals(Severity.WARNING, ind.indicators().get(0).severity(), "0 = never critical");
        cfg.values.put(IamConfigKeys.LOCKED_WARN, 0L);
        assertEquals(Severity.OK, ind.indicators().get(0).severity());
    }
}
