package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.qm.api.VisionInspectionProvider;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Stub vision provider. It does not analyse pixels: defects are read from markers in the image reference, {@code ...?defect=scratch@9100;defect=dent@4000} (type@confidence in basis
 * points), so scenario tests and demos are deterministic. A reference without a marker is a clean image at 98 % confidence. Defect types outside the checkpoint's classes are ignored.
 */
@Component
public class StubVisionProvider implements VisionInspectionProvider {
    @Override public String id() { return "STUB"; }

    @Override
    public Result inspect(Request r) {
        List<Defect> defects = new ArrayList<>();
        String ref = r.imageRef() == null ? "" : r.imageRef();
        int at = ref.indexOf('?');
        if (at >= 0) for (String part : ref.substring(at + 1).split("[;&]")) {
            if (!part.startsWith("defect=")) continue;
            String[] tc = part.substring(7).split("@");
            int bp = 9000;
            if (tc.length > 1) try { bp = Math.max(0, Math.min(10000, Integer.parseInt(tc[1].trim()))); } catch (NumberFormatException e) { continue; }
            String type = tc[0].trim();
            if (type.isEmpty() || (!r.defectClasses().isEmpty() && r.defectClasses().stream().noneMatch(type::equalsIgnoreCase))) continue;
            defects.add(new Defect(type, bp, "region-" + (defects.size() + 1)));
        }
        return new Result(defects, defects.isEmpty() ? 9800 : defects.stream().mapToInt(Defect::confidenceBp).max().getAsInt(), "stub-1");
    }
}
