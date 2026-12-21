package org.springframework.security.core;
import java.util.Collection;
public interface Authentication {
    Object getPrincipal();
    Object getCredentials();
    boolean isAuthenticated();
    Collection<? extends GrantedAuthority> getAuthorities();
    String getName();
}
