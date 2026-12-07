package com.alphaxine.alphavyne.plm.internal.vault;

import java.util.Map;

/** Converts a vault revision to a neutral display form (for the viewer, PLM-005). Real converters (OpenCascade, CAD vendor SDKs, cloud services) are external and need approval A-80; the stub reports that none is configured. */
public interface GeometryConverter {
    /** @param status CONVERTED, NOT_CONFIGURED (stub) or UNSUPPORTED; @param payload viewer data when converted. */
    record Result(String status, String message, Map<String, Object> payload) {}

    Result convert(String format, String fileName, byte[] content);
}
