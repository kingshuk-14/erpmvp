package org.springframework.security.oauth2.jwt;

import com.alphaxine.alphavyne.platform.common.Json;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;

/**
 * STUB of Spring Security's NimbusJwtDecoder (same factory/builder names, JDK crypto inside). Verifies exactly the configured
 * algorithm (so "none" and HS256-with-public-key are refused), the signature, then the validator. NOT the Nimbus library.
 */
public final class NimbusJwtDecoder implements JwtDecoder {
    private final String alg;
    private final Function<Map<String, Object>, Function<String, Boolean>> verifierFactory;   // header -> (signingInput|sig -> ok)
    private OAuth2TokenValidator<Jwt> validator = new JwtTimestampValidator();

    private NimbusJwtDecoder(String alg, Function<Map<String, Object>, Function<String, Boolean>> f) { this.alg = alg; this.verifierFactory = f; }

    public void setJwtValidator(OAuth2TokenValidator<Jwt> v) { this.validator = v; }

    public static SecretKeyJwtDecoderBuilder withSecretKey(SecretKey k) { return new SecretKeyJwtDecoderBuilder(k); }
    public static PublicKeyJwtDecoderBuilder withPublicKey(RSAPublicKey k) { return new PublicKeyJwtDecoderBuilder(k); }
    public static JwkSetUriJwtDecoderBuilder withJwkSetUri(String uri) { return new JwkSetUriJwtDecoderBuilder(uri); }

    public static final class SecretKeyJwtDecoderBuilder {
        private final SecretKey key; private String alg = "HS256";
        SecretKeyJwtDecoderBuilder(SecretKey k) { key = k; }
        public SecretKeyJwtDecoderBuilder macAlgorithm(MacAlgorithm a) { alg = a.getName(); return this; }
        public NimbusJwtDecoder build() {
            return new NimbusJwtDecoder(alg, h -> in -> {
                try {
                    Mac mac = Mac.getInstance("HmacSHA256"); mac.init(key);
                    int i = in.lastIndexOf('|');
                    return MessageDigest.isEqual(mac.doFinal(in.substring(0, i).getBytes(StandardCharsets.UTF_8)), Base64.getUrlDecoder().decode(in.substring(i + 1)));
                } catch (GeneralSecurityException e) { return false; }
            });
        }
    }

    public static final class PublicKeyJwtDecoderBuilder {
        private final PublicKey key; private String alg = "RS256";
        PublicKeyJwtDecoderBuilder(PublicKey k) { key = k; }
        public PublicKeyJwtDecoderBuilder signatureAlgorithm(SignatureAlgorithm a) { alg = a.getName(); return this; }
        public NimbusJwtDecoder build() { return new NimbusJwtDecoder(alg, h -> rsa(key)); }
    }

    public static final class JwkSetUriJwtDecoderBuilder {
        private final String uri; private String alg = "RS256";
        JwkSetUriJwtDecoderBuilder(String uri) { this.uri = uri; }
        public JwkSetUriJwtDecoderBuilder jwsAlgorithm(SignatureAlgorithm a) { alg = a.getName(); return this; }
        public NimbusJwtDecoder build() {
            StubJwksKeySource src = new StubJwksKeySource(uri, Clock.systemUTC());
            return new NimbusJwtDecoder(alg, h -> {
                PublicKey k = h.get("kid") instanceof String kid ? src.key(kid) : null;
                return k == null ? in -> false : rsa(k);
            });
        }
    }

    private static Function<String, Boolean> rsa(PublicKey key) {
        return in -> {
            try {
                int i = in.lastIndexOf('|');
                Signature s = Signature.getInstance("SHA256withRSA"); s.initVerify(key);
                s.update(in.substring(0, i).getBytes(StandardCharsets.UTF_8));
                return s.verify(Base64.getUrlDecoder().decode(in.substring(i + 1)));
            } catch (GeneralSecurityException | IllegalArgumentException e) { return false; }
        };
    }

    @Override
    public Jwt decode(String token) {
        if (token == null) throw new BadJwtException("An error occurred while attempting to decode the Jwt: malformed");
        String[] p = token.split("\\.", -1);
        if (p.length != 3 || p[0].isEmpty() || p[1].isEmpty() || p[2].isEmpty()) throw new BadJwtException("malformed token");
        Map<String, Object> header, claims;
        try {
            header = Json.parseObject(new String(Base64.getUrlDecoder().decode(p[0]), StandardCharsets.UTF_8));
            claims = Json.parseObject(new String(Base64.getUrlDecoder().decode(p[1]), StandardCharsets.UTF_8));
            Base64.getUrlDecoder().decode(p[2]);
        } catch (RuntimeException e) { throw new BadJwtException("malformed token"); }
        if (!alg.equals(header.get("alg"))) throw new BadJwtException("unsupported algorithm");
        if (!verifierFactory.apply(header).apply(p[0] + "." + p[1] + "|" + p[2])) throw new BadJwtException("Signed JWT rejected: Invalid signature");
        Jwt jwt = new Jwt(token, null, null, header, claims);
        OAuth2TokenValidatorResult r = validator.validate(jwt);
        if (r.hasErrors()) throw new JwtValidationException("Jwt validation failed");
        return jwt;
    }
}
