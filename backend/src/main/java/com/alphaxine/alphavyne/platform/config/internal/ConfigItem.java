package com.alphaxine.alphavyne.platform.config.internal;

import java.time.Instant;

public record ConfigItem(String key, String scope, int version, String status, Object value, String comment,
                         String createdBy, Instant createdAt, String activatedBy, Instant activatedAt) {
    public static final String DRAFT = "DRAFT";
    public static final String ACTIVE = "ACTIVE";
    public static final String SUPERSEDED = "SUPERSEDED";
    public static final String DISCARDED = "DISCARDED";
}
