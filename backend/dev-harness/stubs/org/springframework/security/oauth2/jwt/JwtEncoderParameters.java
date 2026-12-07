package org.springframework.security.oauth2.jwt;
public final class JwtEncoderParameters {
    final JwsHeader header; final JwtClaimsSet claims;
    private JwtEncoderParameters(JwsHeader h, JwtClaimsSet c) { header = h; claims = c; }
    public static JwtEncoderParameters from(JwsHeader h, JwtClaimsSet c) { return new JwtEncoderParameters(h, c); }
    public static JwtEncoderParameters from(JwtClaimsSet c) { return new JwtEncoderParameters(null, c); }
}
