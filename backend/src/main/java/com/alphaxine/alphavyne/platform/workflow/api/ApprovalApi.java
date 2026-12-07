package com.alphaxine.alphavyne.platform.workflow.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Maker-checker approvals. A module (usually the DocEngine) submits a document; if an active approval chain matches the document type,
 * company and amount, an approval request is opened and the document waits. With no matching chain {@link #submit} returns empty and the
 * caller proceeds at once. Joins the caller's transaction.
 */
public interface ApprovalApi {
    record Step(int level, String permission, String label) {}

    /**
     * @param docType  e.g. "mm.PO"
     * @param context  opaque data returned to the listener on decision (e.g. the action to run)
     */
    record Request(String id, String docType, String docId, String companyCode, long amount, String currency, String maker, String title,
                   String status, int currentLevel, List<Step> steps, List<Map<String, Object>> history, Map<String, Object> context) {
        public Step currentStep() { return steps.stream().filter(s -> s.level() == currentLevel).findFirst().orElse(null); }
    }

    Optional<Request> submit(String docType, String docId, String companyCode, long amount, String currency, String maker, String title,
                             Map<String, Object> context);

    /** The latest request of a document, if any. */
    Optional<Request> latest(String docType, String docId);
}
