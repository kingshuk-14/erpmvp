package org.springframework.security.core.authority;
public final class SimpleGrantedAuthority implements org.springframework.security.core.GrantedAuthority {
    private final String a;
    public SimpleGrantedAuthority(String a) { this.a = a; }
    public String getAuthority() { return a; }
}
