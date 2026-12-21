package com.alphaxine.alphavyne.platform.privacy.api;

import com.alphaxine.alphavyne.platform.security.Principal;

/** Read-access log for reads that do not go through the document engine (a revealed bank account, a diversity report). Does nothing while privacy.readlog.enabled is off; never throws. */
public interface ReadAccessLog {
    /** @param dataClass free short label of what was read, e.g. BANK, PERSONAL, PAY; @param via where, e.g. "hcm.employee.reveal" */
    void record(String module, String kind, String number, String dataClass, String via, Principal by);
}
