package org.springframework.security.authentication;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
public abstract class AbstractAuthenticationToken implements Authentication {
    private final List<GrantedAuthority> authorities; private boolean authenticated;
    protected AbstractAuthenticationToken(Collection<? extends GrantedAuthority> a) { authorities = a == null ? List.of() : List.copyOf(a); }
    public Collection<? extends GrantedAuthority> getAuthorities() { return authorities; }
    public void setAuthenticated(boolean b) { authenticated = b; }
    public boolean isAuthenticated() { return authenticated; }
    public String getName() { return String.valueOf(getPrincipal()); }
}
