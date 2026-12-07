package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.platform.ai.api.AiPermissions;
import com.alphaxine.alphavyne.platform.ai.internal.AiConfigKeys;
import com.alphaxine.alphavyne.platform.audit.api.AuditPermissions;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.config.api.ConfigPermissions;
import com.alphaxine.alphavyne.platform.config.internal.ConfigService;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.iam.internal.AuthSettings;
import com.alphaxine.alphavyne.platform.iam.internal.IamService;
import com.alphaxine.alphavyne.platform.iam.internal.IamJwtValidators;
import com.alphaxine.alphavyne.platform.iam.internal.LocalTokenService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import com.alphaxine.alphavyne.platform.iam.internal.PasswordHasher;
import com.alphaxine.alphavyne.platform.iam.internal.PermissionSync;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingPermissions;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.org.api.OrgPermissions;
import com.alphaxine.alphavyne.platform.org.internal.OrgService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Wires the real services over in-memory stores, with a controllable clock and a recording audit log. */
public class TestEnv {
    public static final class MutableClock extends Clock {
        private Instant now;
        public MutableClock(Instant start) { this.now = start; }
        public void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    public static final byte[] SECRET = "0123456789abcdef0123456789abcdef-test".getBytes();

    public final MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    public final RecordingAudit audit = new RecordingAudit();
    public final InMemoryIamStore iamStore = new InMemoryIamStore();
    public final InMemorySecurityStore secStore = new InMemorySecurityStore();
    public final InMemoryNumberRangeStore numberStore = new InMemoryNumberRangeStore();
    public final InMemoryOrgStore orgStore = new InMemoryOrgStore();
    public final InMemoryMasterDataStore mdStore = new InMemoryMasterDataStore();
    public final InMemoryConfigStore configStore = new InMemoryConfigStore();
    public final AuthSettings settings;
    public final LocalTokenService tokens;
    public final JwtDecoder decoder;
    public final IamService iam;
    public final com.alphaxine.alphavyne.platform.iam.internal.SecurityPolicyService policy;
    public final com.alphaxine.alphavyne.platform.iam.internal.MfaGate gate;
    public com.alphaxine.alphavyne.platform.iam.internal.MfaService mfa;
    public final PermissionSync sync;
    public final NumberingService numbering;
    public final MasterDataService masterData;
    public final OrgService org;
    public final ConfigService config;

    public static List<PermissionProvider> providers() {
        return List.of(new IamPermissions(), new AuditPermissions(), new OrgPermissions(), new MasterDataPermissions(),
                new NumberingPermissions(), new ConfigPermissions(), new AiPermissions(), new FiPermissions(), new DocumentPermissions(),
                new com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions(), new com.alphaxine.alphavyne.platform.events.api.EventPermissions(),
                new com.alphaxine.alphavyne.platform.records.api.RecordPermissions());
    }

    public TestEnv() { this(false, false); }

    /** A test double for the gate; unit tests that are not about MFA sign in with the password alone. */
    public static final com.alphaxine.alphavyne.platform.iam.internal.MfaGate NO_MFA = (u, p) -> false;

    public TestEnv(boolean oidc, boolean fourEyes) { this(oidc, fourEyes, NO_MFA); }

    /** Real MFA policy (default ON, always for administrators). */
    public static TestEnv withMfa() { return new TestEnv(false, false, null); }

    public TestEnv(boolean oidc, boolean fourEyes, com.alphaxine.alphavyne.platform.iam.internal.MfaGate g) {
        settings = new AuthSettings(oidc ? "oidc" : "local", 12, 5, Duration.ofMinutes(15), true, "preferred_username");
        tokens = localTokens();
        decoder = localDecoder();
        policy = new com.alphaxine.alphavyne.platform.iam.internal.SecurityPolicyService(secStore, settings, audit, clock);
        gate = g != null ? g : new com.alphaxine.alphavyne.platform.iam.internal.PolicyMfaGate(policy);
        iam = new IamService(iamStore, new PasswordHasher(1000), tokens, settings, audit, clock, policy, gate, secStore);
        mfa = new com.alphaxine.alphavyne.platform.iam.internal.MfaService(iam, iamStore, secStore,
                new com.alphaxine.alphavyne.platform.iam.internal.SecretCipher("test-mfa-key-test-mfa-key-test-mfa-key"), decoder, audit, clock, policy, settings, gate);
        sync = new PermissionSync(iamStore, providers());
        sync.sync();
        numbering = new NumberingService(numberStore, audit);
        masterData = new MasterDataService(mdStore, numbering, audit, clock);
        org = new OrgService(orgStore, masterData, audit);
        config = new ConfigService(configStore, audit, clock, List.of(new AiConfigKeys(), new com.alphaxine.alphavyne.platform.iam.internal.IamConfigKeys()), fourEyes,
                "transport-key-transport-key-transport-key");
    }

    /** Same, but with an alternative token verifier (OIDC tests). */
    public TestEnv(JwtDecoder oidcDecoder, boolean autoProvision) { this(oidcDecoder, autoProvision, NO_MFA); }

    public TestEnv(JwtDecoder oidcDecoder, boolean autoProvision, com.alphaxine.alphavyne.platform.iam.internal.MfaGate g) {
        settings = new AuthSettings("oidc", 12, 5, Duration.ofMinutes(15), autoProvision, "preferred_username");
        tokens = localTokens();
        decoder = oidcDecoder;
        policy = new com.alphaxine.alphavyne.platform.iam.internal.SecurityPolicyService(secStore, settings, audit, clock);
        gate = g != null ? g : new com.alphaxine.alphavyne.platform.iam.internal.PolicyMfaGate(policy);
        iam = new IamService(iamStore, new PasswordHasher(1000), tokens, settings, audit, clock, policy, gate, secStore);
        mfa = new com.alphaxine.alphavyne.platform.iam.internal.MfaService(iam, iamStore, secStore,
                new com.alphaxine.alphavyne.platform.iam.internal.SecretCipher("test-mfa-key-test-mfa-key-test-mfa-key"), decoder, audit, clock, policy, settings, gate);
        sync = new PermissionSync(iamStore, providers());
        sync.sync();
        numbering = new NumberingService(numberStore, audit);
        masterData = new MasterDataService(mdStore, numbering, audit, clock);
        org = new OrgService(orgStore, masterData, audit);
        config = new ConfigService(configStore, audit, clock, List.of(new AiConfigKeys(), new com.alphaxine.alphavyne.platform.iam.internal.IamConfigKeys()), false, "");
    }

    private LocalTokenService localTokens() {
        return new LocalTokenService(new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(SECRET, "HmacSHA256"))), clock, Duration.ofHours(8));
    }

    private JwtDecoder localDecoder() {
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(SECRET, "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        d.setJwtValidator(IamJwtValidators.local(clock));
        return d;
    }

    /** What the resource-server filter does for a bearer token: decode/verify, then load the caller. A bad token is a 401. */
    public Principal authenticate(String token) {
        try {
            return iam.authenticate(decoder.decode(token).getClaims());
        } catch (JwtException e) {
            throw new com.alphaxine.alphavyne.platform.common.PlatformException.Unauthorized("Invalid or expired token.");
        }
    }

    public static final String PW = "correct-horse-battery";

    /** Creates a local user and returns its principal. */
    public Principal user(String name, List<String> roles, Map<String, List<String>> scopes) {
        iam.createUser(new IamService.NewUser(name, name + " (test)", null, PW, roles, scopes), "test");
        return authenticate(iam.login(name, PW).token());
    }

    public Principal admin() { return user("admin", List.of("ADMIN"), Map.of("COMPANY_CODE", List.of("*"), "PLANT", List.of("*"))); }

    /** A principal with exactly these permissions and scopes (no persistence). */
    public static Principal principal(String name, Set<String> perms, Map<String, Set<String>> scopes) {
        return new Principal("id-" + name, name, name, perms, scopes);
    }
}
