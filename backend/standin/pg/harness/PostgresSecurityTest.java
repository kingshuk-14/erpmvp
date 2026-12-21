package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import com.alphaxine.alphavyne.platform.iam.internal.SecurityStore;
import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The REAL JdbcSecurityStore (MFA, recovery codes, password history, policy) against PostgreSQL via the psql-backed JdbcTemplate stand-in. */
class PostgresSecurityTest {
    @Test void securityStoreWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        PgBackend pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try {
            JdbcTemplate jdbc = new JdbcTemplate();
            Constructor<?> ci = Class.forName("com.alphaxine.alphavyne.platform.iam.internal.JdbcIamStore").getDeclaredConstructor(JdbcTemplate.class);
            ci.setAccessible(true);
            IamStore iam = (IamStore) ci.newInstance(jdbc);
            Constructor<?> cs = Class.forName("com.alphaxine.alphavyne.platform.iam.internal.JdbcSecurityStore").getDeclaredConstructor(JdbcTemplate.class);
            cs.setAccessible(true);
            SecurityStore sec = (SecurityStore) cs.newInstance(jdbc);
            Instant now = Instant.parse("2026-11-25T10:00:00.123456Z");
            String uid = UUID.randomUUID().toString();
            iam.insertUser(new IamStore.User(uid, "mfa.user", "MFA User", null, "pbkdf2-sha256$1000$AA==$AA==", "LOCAL", true, 0, null, now));

            assertTrue(sec.policy().isEmpty());
            sec.setPolicy("mfa.required_for_all", "false", "admin", now);
            sec.setPolicy("mfa.required_for_all", "true", "admin", now);      // upsert
            assertEquals("true", sec.policy().get("mfa.required_for_all"));

            assertTrue(sec.mfa(uid).isEmpty());
            sec.saveMfa(new SecurityStore.Mfa(uid, "enc-secret", false, 0, now));
            assertFalse(sec.mfa(uid).orElseThrow().confirmed());
            sec.saveMfa(new SecurityStore.Mfa(uid, "enc-secret-2", true, 0, now));    // replace
            SecurityStore.Mfa m = sec.mfa(uid).orElseThrow();
            assertTrue(m.confirmed());
            assertEquals("enc-secret-2", m.secretEnc());
            assertEquals(now, m.enrolledAt());

            assertTrue(sec.advanceMfaStep(uid, 100));
            assertFalse(sec.advanceMfaStep(uid, 100), "same step again is a replay");
            assertFalse(sec.advanceMfaStep(uid, 99));
            assertTrue(sec.advanceMfaStep(uid, 101));
            assertEquals(101, sec.mfa(uid).orElseThrow().lastStep());

            sec.replaceRecoveryCodes(uid, List.of("h1", "h2", "h3"));
            assertEquals(3, sec.recoveryCodesLeft(uid));
            assertTrue(sec.consumeRecoveryCode(uid, "h2", now));
            assertFalse(sec.consumeRecoveryCode(uid, "h2", now), "single use");
            assertFalse(sec.consumeRecoveryCode(uid, "nope", now));
            assertEquals(2, sec.recoveryCodesLeft(uid));
            sec.saveMfa(new SecurityStore.Mfa(uid, "enc-3", true, 0, now));            // re-enrolment voids old codes
            assertEquals(0, sec.recoveryCodesLeft(uid));

            assertTrue(sec.lastPasswordChange(uid).isEmpty(), "no history yet");
            sec.addPasswordHistory(uid, "p1", now.minusSeconds(3600));
            sec.addPasswordHistory(uid, "p2", now.minusSeconds(60));
            sec.addPasswordHistory(uid, "p3", now);
            assertEquals(now.toEpochMilli() / 1000, sec.lastPasswordChange(uid).orElseThrow().toEpochMilli() / 1000, "password age comes from the newest history entry");
            assertEquals(List.of("p3", "p2"), sec.passwordHistory(uid, 2));

            sec.deleteMfa(uid);
            assertTrue(sec.mfa(uid).isEmpty());
            // A-820: iam.app_user.password_must_change (iam V4): NOT NULL, default false, set and cleared through the real store, a new row defaults to false
            assertFalse(sec.passwordMustChange(uid), "existing and new rows default to false");
            sec.setPasswordMustChange(uid, true);
            assertTrue(sec.passwordMustChange(uid));
            assertEquals("true", pg.one("SELECT password_must_change::text FROM iam.app_user WHERE id = '" + uid + "'"), "stored in the column");
            sec.setPasswordMustChange(uid, false);
            assertFalse(sec.passwordMustChange(uid));
            assertFalse(sec.passwordMustChange(UUID.randomUUID().toString()), "an unknown user is not flagged");
            System.out.println("PASS  A-820 password_must_change column: default false, set, clear");
            System.out.println("PASS  security store: policy upsert, MFA save/replace/step replay guard, recovery codes single use, history order");
        } finally {
            JdbcTemplate.BACKEND = null;
            pg.close();
        }
    }
}
