package com.alphaxine.alphavyne.fi.internal.service;

public record IntegrityResult(boolean ok, int checked, String brokenAt, String reason) {}
