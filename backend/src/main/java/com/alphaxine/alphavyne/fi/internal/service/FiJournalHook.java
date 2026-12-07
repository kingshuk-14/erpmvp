package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiJournalHook implements DocHook {
    private final JournalRequestService journals;

    public FiJournalHook(JournalRequestService journals) { this.journals = journals; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.PARKJV; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return journals.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return "post".equals(a) ? journals.post(d, by) : d; }
}
