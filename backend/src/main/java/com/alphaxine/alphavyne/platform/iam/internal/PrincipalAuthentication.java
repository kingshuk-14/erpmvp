package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Spring Security authentication carrying AlphaVyne's {@link Principal}; authorities are the permission codes ("PERM_x.y.z"). */
public final class PrincipalAuthentication extends AbstractAuthenticationToken {
    private final Principal principal;
    private final List<String> amr;

    public PrincipalAuthentication(Principal principal, List<String> amr) {
        super(principal.permissions().stream().sorted().map(p -> new SimpleGrantedAuthority("PERM_" + p)).toList());
        this.principal = principal;
        this.amr = amr;
        setAuthenticated(true);
    }

    @Override public Object getPrincipal() { return principal; }
    public Principal principal() { return principal; }
    /** Authentication methods references asserted by the token (e.g. "pwd", "otp"); empty if absent. */
    public List<String> amr() { return amr; }
    public Object getCredentials() { return ""; }
    @Override public String getName() { return principal.username(); }
}
