package org.springframework.security.oauth2.jwt;
public interface JwtEncoder { Jwt encode(JwtEncoderParameters parameters) throws JwtException; }
