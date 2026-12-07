package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.Instant;

public record AuditRecord(Instant at, String user, String action, String detail) {}
