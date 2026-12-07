package com.alphaxine.alphavyne.platform.security;

import java.util.regex.Pattern;

/** One entry of the permission catalogue. Codes are {@code module.object.action}, lower_snake_case. */
public record PermissionDef(String code, String description) {
    public static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*");

    public PermissionDef {
        if (code == null || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Permission code must be module.object.action: " + code);
        }
    }

    public String module() { return code.substring(0, code.indexOf('.')); }

    public String object() { return code.split("\\.")[1]; }

    public String action() { return code.split("\\.")[2]; }
}
