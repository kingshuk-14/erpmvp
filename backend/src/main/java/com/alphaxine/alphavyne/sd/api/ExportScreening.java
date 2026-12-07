package com.alphaxine.alphavyne.sd.api;

import java.util.List;

/**
 * Export-compliance screening hook (SD-011). An adapter looks at the destination country, the business partner and the materials of an order and returns hits. No legal rule
 * is built in: the shipped adapter only matches against restrictions the customer loads as reference data; a commercial screening service or a customs system would be another
 * adapter (rules B1, B2, B8; approval A-141).
 */
public interface ExportScreening {
    record Subject(String country, String partner, List<String> materials) {}

    /** @param action BLOCK or REVIEW */
    record Hit(String source, String subjectType, String subject, String action, String reason) {}

    String name();

    List<Hit> screen(Subject subject);
}
