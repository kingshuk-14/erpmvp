package org.springframework.security.oauth2.jwt;
import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;
public final class JwsHeader {
    final String alg;
    private JwsHeader(String a) { alg = a; }
    public static Builder with(JwsAlgorithm a) { return new Builder(a.getName()); }
    public static final class Builder { private final String a; Builder(String a) { this.a = a; } public JwsHeader build() { return new JwsHeader(a); } }
}
