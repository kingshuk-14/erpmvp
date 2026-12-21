package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;

/**
 * A reason to send a quotation or order through approval before it is sent or confirmed (SD-030). The sales module ships triggers for value and discount depth; other modules (costing, margin) contribute more
 * by providing a bean of this type. A trigger returns the reasons that apply (empty = none); it must not change anything.
 */
public interface SdApprovalTrigger {
    /** @param kind QUOTATION or ORDER; @param action send or confirm. */
    List<String> reasons(String kind, String action, Doc doc);
}
