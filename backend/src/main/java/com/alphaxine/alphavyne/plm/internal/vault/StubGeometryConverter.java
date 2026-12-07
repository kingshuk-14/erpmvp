package com.alphaxine.alphavyne.plm.internal.vault;

import java.util.Map;
import org.springframework.stereotype.Component;

/** Stand-in for a 3D converter: reports that no converter is configured. Replaced by a real adapter bean after approval A-80. */
@Component
public class StubGeometryConverter implements GeometryConverter {
    @Override public Result convert(String format, String fileName, byte[] content) {
        return new Result("NOT_CONFIGURED", "No geometry converter is configured for " + format + " (stub). The file is stored and hashed; configure a converter adapter (approvals A-80) to view it.", Map.of());
    }
}
