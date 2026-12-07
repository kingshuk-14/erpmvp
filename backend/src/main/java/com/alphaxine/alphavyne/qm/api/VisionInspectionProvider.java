package com.alphaxine.alphavyne.qm.api;

import java.util.List;

/**
 * Provider seam for computer-vision defect detection (QM-007, PP-006). The shipped provider ({@code STUB}) reads a marker out of the image reference and never looks at pixels;
 * a camera/model service (cloud or on-prem) is another implementation selected per checkpoint (see approval A-30 for camera, model and image-data decisions).
 * Only a reference to the image travels here, never the image content.
 */
public interface VisionInspectionProvider {
    String id();

    Result inspect(Request request);

    record Request(String checkpoint, String model, String imageRef, List<String> defectClasses) {}

    record Defect(String type, int confidenceBp, String region) {}

    record Result(List<Defect> defects, int overallConfidenceBp, String modelVersion) {}
}
