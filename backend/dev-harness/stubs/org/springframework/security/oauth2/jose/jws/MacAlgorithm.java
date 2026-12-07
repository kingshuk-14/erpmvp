package org.springframework.security.oauth2.jose.jws;
public enum MacAlgorithm implements JwsAlgorithm { HS256; public String getName() { return name(); } }
