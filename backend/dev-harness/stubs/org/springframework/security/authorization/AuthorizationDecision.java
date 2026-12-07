package org.springframework.security.authorization;
public class AuthorizationDecision { private final boolean g; public AuthorizationDecision(boolean g) { this.g = g; } public boolean isGranted() { return g; } }
