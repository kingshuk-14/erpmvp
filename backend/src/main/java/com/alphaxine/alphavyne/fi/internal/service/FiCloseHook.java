package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiCloseHook implements DocHook {
    private final CloseService close;

    public FiCloseHook(CloseService close) { this.close = close; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.CLOSERUN; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return close.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return close.onTransition(d, a, p, by); }
}
