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

    private final FiBankW2Service w2;

    public FiBankHook(BankReconciliationService bank) { this(bank, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public FiBankHook(BankReconciliationService bank, FiBankW2Service w2) { this.bank = bank; this.w2 = w2; }

    @Override public String module() { return "fi"; }
    @Override public String kind() { return FiDocTypes.BANKSTMT; }
    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return bank.beforeSave(d); }
    @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
        if (w2 != null && "import".equals(a)) d = w2.prepareImport(d);
        if (w2 != null && "post_rules".equals(a)) return w2.postByRules(d, by);
        return bank.onTransition(d, a, p, by);
    }
}
