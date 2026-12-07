package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Called by the resource server after the JWT signature and claims are valid: loads the caller's CURRENT roles, permissions
 * and org scopes (a role change or deactivation applies at once) and returns the authentication. An unknown, inactive or
 * unprovisioned user becomes a 401 through the entry point.
 */
public final class PrincipalJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final IamService iam;

    public PrincipalJwtConverter(IamService iam) { this.iam = iam; }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        try {
            Principal p = iam.authenticate(jwt.getClaims());
            return new PrincipalAuthentication(p, IamService.amrOf(jwt.getClaims()));
        } catch (PlatformException.Unauthorized e) {
            throw new BadCredentialsException(e.getMessage());
        }
    }
}
