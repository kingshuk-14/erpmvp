package com.alphaxine.alphavyne.platform.workflow.api;

import java.util.List;

/** Who has named this person as their substitute for a document type today (PLATFORM-024, HCM-113). Empty when delegation is switched off (workflow.delegation.enabled), so a caller never has to check the flag. */
public interface DelegationLookup {
    List<String> delegatorsOf(String substitute, String docType);
}
