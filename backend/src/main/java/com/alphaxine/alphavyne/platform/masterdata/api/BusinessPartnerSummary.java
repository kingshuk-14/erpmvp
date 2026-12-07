package com.alphaxine.alphavyne.platform.masterdata.api;

import java.util.List;

/** The slice of a business partner other modules (and AI tools) may rely on. */
public record BusinessPartnerSummary(String number, String name, String kind, String country, List<String> roles, boolean active) {}
