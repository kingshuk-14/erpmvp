package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Approval by link (PLATFORM-052): a signed link to one approval request for one named approver, with an expiry. It is a deep link, not a login: the approver still signs in, and the person who opens
 * it must be the one it was made for and must still be able to decide the request right now. It works until the request is decided, so it can be used for one decision only. Fail closed: switched off,
 * no secret, a bad signature, an expired link or another person all end in a refusal. Approval without signing in is NOT built (A-2010).
 */
@Service
public class ApprovalLinkService {
    public static final String ENABLED = "workflow.approval_link.enabled", HOURS = "workflow.approval_link.valid_hours", SECRET_REF = "workflow.approval_link.secret_ref";
    private final ApprovalDecisionService decisions;
    private final ConfigApi config;
    private final SecretRefs secrets;
    private final Clock clock;
    private final AuditLog audit;

    public ApprovalLinkService(ApprovalDecisionService decisions, ConfigApi config, SecretRefs secrets, Clock clock, AuditLog audit) {
        this.decisions = decisions; this.config = config; this.secrets = secrets; this.clock = clock; this.audit = audit;
    }

    public boolean enabled() { return config.bool(ENABLED, "*"); }

    private void requireOn() { if (!enabled()) throw new PlatformException.Conflict("Approval by link is switched off (" + ENABLED + ")."); }

    private byte[] key() {
        String ref = config.string(SECRET_REF, "*");
        String v = ref == null || ref.isBlank() ? null : secrets.resolve(ref.trim()).orElse(null);
        if (v == null || v.length() < 32) throw new PlatformException.Conflict("Approval by link has no usable signing secret (" + SECRET_REF + "). No link was made or accepted.");
        return v.getBytes(StandardCharsets.UTF_8);
    }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    private byte[] sign(String payload) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key(), "HmacSHA256"));
            return m.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private boolean mayDecide(String number, Principal who) {
        return decisions.inbox(who).stream().anyMatch(d -> d.number().equals(number));
    }

    /** A link for a request the caller can decide now. */
    public java.util.Map<String, Object> create(String requestNumber, Principal by) {
        requireOn();
        if (!mayDecide(requestNumber, by)) throw new PlatformException.Forbidden("You cannot decide request " + requestNumber + " now, so no link is made for it.");
        long hours = Math.max(1, config.number(HOURS, "*"));
        long exp = clock.instant().getEpochSecond() + hours * 3600;
        String payload = "v1|" + requestNumber + "|" + by.username() + "|" + exp;
        String token = b64(payload.getBytes(StandardCharsets.UTF_8)) + "." + b64(sign(payload));
        audit.record(AuditEvent.of(by.username(), "workflow", "APPROVAL_LINK_CREATED", "approval_request", requestNumber).withDetail("valid " + hours + " h"));
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("token", token, "path", "/approvals?link=" + token, "validHours", hours);
    }

    private String[] verify(String token, Principal who) {
        requireOn();
        if (token == null || token.length() > 600 || token.indexOf('.') < 1) throw new PlatformException.NotFound("This link is not valid.");
        int dot = token.indexOf('.');
        String payload;
        byte[] sig;
        try {
            payload = new String(Base64.getUrlDecoder().decode(token.substring(0, dot)), StandardCharsets.UTF_8);
            sig = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        } catch (IllegalArgumentException e) { throw new PlatformException.NotFound("This link is not valid."); }
        if (!MessageDigest.isEqual(sig, sign(payload))) throw new PlatformException.NotFound("This link is not valid.");
        String[] p = payload.split("\\|");
        if (p.length != 4 || !p[0].equals("v1")) throw new PlatformException.NotFound("This link is not valid.");
        if (clock.instant().getEpochSecond() > Long.parseLong(p[3])) throw new PlatformException.NotFound("This link has expired. Open the request from your approvals list.");
        if (!p[2].equals(who.username())) throw new PlatformException.Forbidden("This link was made for another person.");
        if (!mayDecide(p[1], who)) throw new PlatformException.NotFound("This request has been decided or is no longer waiting for you.");
        return p;
    }

    public Doc open(String token, Principal who) {
        String[] p = verify(token, who);
        return decisions.inbox(who).stream().filter(d -> d.number().equals(p[1])).findFirst().orElseThrow();
    }

    public Doc decide(String token, boolean approve, String comment, Principal who) {
        String[] p = verify(token, who);
        audit.record(AuditEvent.of(who.username(), "workflow", approve ? "APPROVAL_BY_LINK" : "REJECTION_BY_LINK", "approval_request", p[1]));
        return decisions.decide(p[1], approve, comment, who);
    }

    @org.springframework.stereotype.Component
    public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Signed deep links to one approval request for one approver (PLATFORM-052). The approver still signs in; approval without signing in is not available (A-2010)", false),
                    new ConfigKeySpec(HOURS, ValueType.NUMBER, "Hours an approval link stays valid (placeholder 48; the choice is A-2010)", 48L),
                    new ConfigKeySpec(SECRET_REF, ValueType.STRING, "Name of the secret (secret store) that signs approval links; at least 32 characters. Without it no link is made or accepted", ""));
        }
    }
}
