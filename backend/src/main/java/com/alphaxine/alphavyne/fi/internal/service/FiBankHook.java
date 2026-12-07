package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiBankHook implements DocHook {
    private final BankReconciliationService bank;

    public FiBankHook(BankReconciliationService bank) { this.bank = bank; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.BANKSTMT; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return bank.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return bank.onTransition(d, a, p, by); }
}
