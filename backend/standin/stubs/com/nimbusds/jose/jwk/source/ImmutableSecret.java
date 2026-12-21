package com.nimbusds.jose.jwk.source;
import javax.crypto.SecretKey;
/** STUB: holds the key; the stub NimbusJwtEncoder reads it. */
public class ImmutableSecret<C extends com.nimbusds.jose.proc.SecurityContext> implements JWKSource<C> {
    public final SecretKey key;
    public ImmutableSecret(SecretKey key) { this.key = key; }
}
