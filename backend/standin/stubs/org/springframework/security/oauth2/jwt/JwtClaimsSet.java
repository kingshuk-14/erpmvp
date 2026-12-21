package org.springframework.security.oauth2.jwt;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
public final class JwtClaimsSet {
    final Map<String, Object> claims;
    private JwtClaimsSet(Map<String, Object> c) { claims = c; }
    public Map<String, Object> getClaims() { return claims; }
    public static Builder builder() { return new Builder(); }
    public static final class Builder {
        private final Map<String, Object> c = new LinkedHashMap<>();
        public Builder issuer(String v) { c.put("iss", v); return this; }
        public Builder subject(String v) { c.put("sub", v); return this; }
        public Builder id(String v) { c.put("jti", v); return this; }
        public Builder issuedAt(Instant v) { c.put("iat", v.getEpochSecond()); return this; }
        public Builder expiresAt(Instant v) { c.put("exp", v.getEpochSecond()); return this; }
        public Builder claim(String n, Object v) { c.put(n, v); return this; }
        public JwtClaimsSet build() { return new JwtClaimsSet(c); }
    }
}
