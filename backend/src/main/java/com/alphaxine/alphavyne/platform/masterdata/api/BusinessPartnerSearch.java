package com.alphaxine.alphavyne.platform.masterdata.api;

import java.util.List;

public interface BusinessPartnerSearch {
    /** Case-insensitive match on name or number, active partners first; at most {@code limit} (capped at 50). */
    List<BusinessPartnerSummary> search(String query, String role, int limit);
}
