package com.alphaxine.alphavyne.platform.workflow.api;

import com.alphaxine.alphavyne.platform.security.Principal;

/** Receives the final decision of an approval request, in the decision's transaction. {@code docType} selects the listener. */
public interface ApprovalListener {
    boolean handles(String docType);

    void decided(ApprovalApi.Request request, boolean approved, String comment, Principal decidedBy);
}
