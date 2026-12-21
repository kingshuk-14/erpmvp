package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record LoginRequest(String username, String password) {}

    /** For "oidc" the UI also needs where to send the browser (issuer, public client id, scope, the acr values to request for step-up); all public information. */
    public record ModeView(String mode, String issuer, String clientId, String scope, String acrValues) {}

    public record MeView(String userId, String username, String displayName, List<String> permissions,
                         Map<String, List<String>> scopes, boolean adminConsole, boolean passwordChangeRequired) {
        static MeView of(Principal p) { return of(p, false); }

        static MeView of(Principal p, boolean passwordChangeRequired) {
            Map<String, List<String>> sc = new TreeMap<>();
            p.scopes().forEach((k, v) -> sc.put(k, new TreeSet<>(v).stream().toList()));
            return new MeView(p.userId(), p.username(), p.displayName(), new TreeSet<>(p.permissions()).stream().toList(),
                    sc, p.has(IamPermissions.ADMIN_CONSOLE), passwordChangeRequired);
        }
    }

    /** Either a session (token + user) or an MFA challenge (mfaRequired, mfaToken, enrolmentRequired). */
    public record LoginResponse(String token, long expiresAt, MeView user, boolean mfaRequired, String mfaToken, boolean enrolmentRequired) {
        static LoginResponse of(IamService.LoginResult r) { return of(r, false); }

        static LoginResponse of(IamService.LoginResult r, boolean passwordChangeRequired) {
            if (r.mfaRequired()) return new LoginResponse(null, 0, null, true, r.mfaToken(), r.enrolmentRequired());
            // A-820: while the password must be changed the session shows no permission and the UI shows only the change-password screen
            Principal p = r.principal();
            if (passwordChangeRequired) p = new Principal(p.userId(), p.username(), p.displayName(), java.util.Set.of(), java.util.Map.of());
            return new LoginResponse(r.token(), r.expiresAt(), MeView.of(p, passwordChangeRequired), false, null, false);
        }
    }

    public record MfaTokenRequest(String mfaToken) {}
    public record MfaCodeRequest(String mfaToken, String code) {}
    public record MfaVerifyRequest(String mfaToken, String code, String recoveryCode) {}
    public record MfaConfirmResponse(List<String> recoveryCodes, LoginResponse login) {}
    public record CodeRequest(String code) {}
    public record RecoveryCodesResponse(List<String> recoveryCodes) {}
    public record ChangePasswordRequest(String currentPassword, String newPassword) {}

    private final IamService iam;
    private final MfaService mfa;

    private final String oidcIssuer, oidcClientId, oidcScope;

    public AuthController(IamService iam, MfaService mfa, @Value("${alphavyne.auth.oidc.issuer:}") String oidcIssuer,
                          @Value("${alphavyne.auth.oidc.client-id:alphavyne-web}") String oidcClientId, @Value("${alphavyne.auth.oidc.scope:openid profile}") String oidcScope) {
        this.iam = iam; this.mfa = mfa; this.oidcIssuer = oidcIssuer; this.oidcClientId = oidcClientId; this.oidcScope = oidcScope;
    }

    /** Lets the UI choose between the local login form and an OIDC redirect. */
    @GetMapping("/mode")
    @PublicEndpoint
    public ModeView mode() {
        return iam.settings().oidc() ? new ModeView("oidc", oidcIssuer, oidcClientId, oidcScope, String.join(" ", iam.settings().oidcMfaAcrValues())) : new ModeView("local", null, null, null, null);
    }

    @PostMapping("/login")
    @PublicEndpoint
    public LoginResponse login(@RequestBody LoginRequest req) {
        if (req == null) throw new PlatformException.BadRequest("Missing body.");
        return respond(iam.login(req.username(), req.password()));
    }

    @PostMapping("/mfa/enrol")
    @PublicEndpoint
    public MfaService.Enrolment mfaEnrol(@RequestBody MfaTokenRequest r) { return mfa.enrol(r.mfaToken()); }

    @PostMapping("/mfa/enrol/confirm")
    @PublicEndpoint
    public MfaConfirmResponse mfaConfirm(@RequestBody MfaCodeRequest r) {
        MfaService.Confirmed c = mfa.confirmEnrol(r.mfaToken(), r.code());
        return new MfaConfirmResponse(c.recoveryCodes(), respond(c.login()));
    }

    @PostMapping("/mfa/verify")
    @PublicEndpoint
    public LoginResponse mfaVerify(@RequestBody MfaVerifyRequest r) { return respond(mfa.verify(r.mfaToken(), r.code(), r.recoveryCode())); }

    private LoginResponse respond(IamService.LoginResult r) { return LoginResponse.of(r, !r.mfaRequired() && iam.passwordChangeRequired(r.principal().userId())); }

    @GetMapping("/mfa/status")
    @RequireAuthenticated
    public MfaService.Status mfaStatus() { return mfa.status(CurrentUser.require().userId(), CurrentUser.require().permissions()); }

    @PostMapping("/mfa/recovery-codes")
    @RequireAuthenticated
    public RecoveryCodesResponse recoveryCodes(@RequestBody CodeRequest r) { return new RecoveryCodesResponse(mfa.regenerateRecoveryCodes(CurrentUser.require().userId(), r.code())); }

    @PostMapping("/password")
    @RequireAuthenticated
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody ChangePasswordRequest r) { iam.changePassword(CurrentUser.require().userId(), r.currentPassword(), r.newPassword()); }

    /** Ends this session on the server (when session tracking is on); the browser then drops its token. */
    @PostMapping("/logout")
    @RequireAuthenticated
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout() { iam.logout(CurrentUser.require().username()); }

    @GetMapping("/me")
    @RequireAuthenticated
    public MeView me() { return MeView.of(CurrentUser.require(), iam.passwordChangeRequired(CurrentUser.require().userId())); }
}
