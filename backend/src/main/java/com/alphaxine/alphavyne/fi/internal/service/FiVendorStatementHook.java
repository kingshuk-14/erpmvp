package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiVendorStatementHook implements DocHook {
    private final VendorStatementService service;

    public FiVendorStatementHook(VendorStatementService service) { this.service = service; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.VENDSTMT; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return service.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return service.onTransition(d, a, p, by); }
}
