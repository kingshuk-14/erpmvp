package com.alphaxine.alphavyne.platform.records.api;

import java.util.List;
import java.util.Map;

/** Request bodies shared by every module's document controller. */
public final class DocRequests {
    private DocRequests() {}

    public record Body(Map<String, Object> header, List<Map<String, Object>> lines, Long version) {}

    public record Action(Map<String, Object> params) {}
}
