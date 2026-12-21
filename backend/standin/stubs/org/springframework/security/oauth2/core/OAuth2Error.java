package org.springframework.security.oauth2.core;
public class OAuth2Error {
    private final String code, description;
    public OAuth2Error(String code, String description, String uri) { this.code = code; this.description = description; }
    public OAuth2Error(String code) { this(code, null, null); }
    public String getErrorCode() { return code; }
    public String getDescription() { return description; }
}
