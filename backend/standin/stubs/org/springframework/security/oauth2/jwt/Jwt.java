package org.springframework.security.oauth2.jwt;
import java.time.Instant;
import java.util.List;
import java.util.Map;
public class Jwt {
    private final String tokenValue; private final Map<String, Object> headers, claims;
    public Jwt(String tokenValue, Instant issuedAt, Instant expiresAt, Map<String, Object> headers, Map<String, Object> claims) {
        this.tokenValue = tokenValue; this.headers = headers; this.claims = claims;
    }
    public String getTokenValue() { return tokenValue; }
    public Map<String, Object> getHeaders() { return headers; }
    public Map<String, Object> getClaims() { return claims; }
    public String getSubject() { return getClaimAsString("sub"); }
    public String getClaimAsString(String n) { return claims.get(n) instanceof String s ? s : null; }
    public Instant getExpiresAt() { return claims.get("exp") instanceof Number n ? Instant.ofEpochSecond(n.longValue()) : null; }
    public Instant getNotBefore() { return claims.get("nbf") instanceof Number n ? Instant.ofEpochSecond(n.longValue()) : null; }
    @SuppressWarnings("unchecked")
    public List<String> getAudience() {
        Object a = claims.get("aud");
        return a instanceof String s ? List.of(s) : a instanceof List<?> l ? (List<String>) l : null;
    }
    public <T> T getClaim(String n) { @SuppressWarnings("unchecked") T t = (T) claims.get(n); return t; }
}
