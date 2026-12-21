package org.springframework.security.oauth2.jose.jws;
public enum SignatureAlgorithm implements JwsAlgorithm { RS256; public String getName() { return name(); } }
