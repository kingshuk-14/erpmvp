package com.alphaxine.alphavyne.platform.workflow.api;

import java.util.Optional;

/**
 * A module that knows who "the manager of the employee on this document" is offers it as a relation an approval chain step can name (PLATFORM-046), for example
 * hcm.employee_manager. The step then needs that person (and the step permission). Must not throw for a missing relation: return empty.
 */
public interface ApproverRelation {
    /** Stable, module-prefixed code a chain step names. */
    String relation();

    String description();

    /** The login of the approver for the document, or empty when none can be determined. @param docType e.g. hcm.LEAVE, @param docId the document number */
    Optional<String> approver(String docType, String docId);
}
