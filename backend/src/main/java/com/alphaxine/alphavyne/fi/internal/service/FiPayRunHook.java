package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiPayRunHook implements DocHook {
    private final PaymentRunService runs;

    public FiPayRunHook(PaymentRunService runs) { this.runs = runs; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.PAYRUN; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return runs.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return runs.onTransition(d, a, p, by); }
}
