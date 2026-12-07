package org.springframework.security.oauth2.jwt;

import com.alphaxine.alphavyne.platform.common.Json;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;

/** STUB of NimbusJwtEncoder: HS256 only (the only mode this product configures), JDK HMAC inside. */
public final class NimbusJwtEncoder implements JwtEncoder {
    private final ImmutableSecret<SecurityContext> secret;

    @SuppressWarnings("unchecked")
    public NimbusJwtEncoder(JWKSource<SecurityContext> source) { this.secret = (ImmutableSecret<SecurityContext>) source; }

    @Override
    public Jwt encode(JwtEncoderParameters p) {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", p.header == null ? "HS256" : p.header.alg);
        header.put("typ", "JWT");
        if (!"HS256".equals(header.get("alg"))) throw new JwtException("stub encoder supports HS256 only");
        String b64h = b64(Json.write(header).getBytes(StandardCharsets.UTF_8));
        String b64c = b64(Json.write(p.claims.claims).getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); mac.init(secret.key);
            String token = b64h + "." + b64c + "." + b64(mac.doFinal((b64h + "." + b64c).getBytes(StandardCharsets.UTF_8)));
            return new Jwt(token, null, null, header, p.claims.claims);
        } catch (GeneralSecurityException e) { throw new JwtException(e.toString()); }
    }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
}
