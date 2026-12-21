package com.alphaxine.alphavyne.qm.api;

import java.util.Optional;

/** What Production and Materials Management need from Quality Management: open an inspection lot when an active plan exists. Joins the caller's transaction. */
public interface InspectionApi {
    /** @param origin GOODS_RECEIPT or PRODUCTION; @param reference the source document (a production order, a goods receipt); @return the lot number, or empty when no active inspection plan applies. */
    Optional<String> createLot(String material, String plant, String origin, String reference, long qtyMilli, String actor);

    /** As above, recording the supplier the goods came from (supplier quality scorecards, QM-008). */
    default Optional<String> createLot(String material, String plant, String origin, String reference, long qtyMilli, String actor, String supplier) {
        return createLot(material, plant, origin, reference, qtyMilli, actor);
    }

    /** In-process inspection (QM-002): opens a lot for the process step (production operation number) when an active IN_PROCESS plan for that material, plant and step exists. */
    default Optional<String> createStepLot(String material, String plant, String step, String reference, long qtyMilli, String actor) { return Optional.empty(); }

    /**
     * Goods receipt (wave 9b): whether the receipt line must be inspected. Like {@link #hasPlan} but supplier-aware: with dynamic modification on, a receipt from a supplier whose quality score
     * qualifies may be skipped, and the skip is recorded (a skipped-receipt document) in the caller's transaction. Call it once per receipt line, and open the lot when it says true.
     */
    default boolean inspectionRequired(String material, String plant, String origin, String supplier, String reference) { return hasPlan(material, plant, origin); }

    /** True when an active inspection plan exists for the material, plant and origin (so that a goods receipt can go to quality stock). */
    default boolean hasPlan(String material, String plant, String origin) { return false; }

    /**
     * Opens a non-conformance report from another module (production rework or scrap, PP-007). Joins the caller's transaction; the report starts OPEN for root-cause analysis in QM.
     * @param sourceKind e.g. PRODORDER; @param sourceRef the document number; @return the NCR number, or empty when the implementation does not support it.
     */
    default Optional<String> raiseNcr(String title, String severity, String material, String sourceKind, String sourceRef, String description, String actor) { return Optional.empty(); }

    /**
     * Vision gate (PP-006): the reasons why this operation of the production order may not be confirmed yet, because a vision checkpoint that holds the operation has no passing result for the order.
     * Empty when nothing holds it.
     */
    default java.util.List<String> visionHolds(String productionOrder, String operation) { return java.util.List.of(); }
}
