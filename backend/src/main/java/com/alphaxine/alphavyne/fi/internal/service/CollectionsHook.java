package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Dispute, promise to pay and collection activity (FI-087). Recording is refused while fi.collections.enabled is off; amounts are positive; a named invoice must exist. */
@Component
public class CollectionsHook implements DocHook {
    private final ConfigApi config;
    private final LedgerStore ledger;

    public CollectionsHook(ConfigApi config, LedgerStore ledger) { this.config = config; this.ledger = ledger; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiB1.DISPUTE; }

    @Override public boolean handles(String k) { return FiB1.DISPUTE.equals(k) || FiB1.PROMISE.equals(k) || FiB1.COLLACT.equals(k); }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String co = d.companyCode() != null ? d.companyCode() : Data.str(d.data(), "companyCode");
        if (!config.bool(FiB1.CFG_COLLECTIONS, co)) throw new PlatformException.Invalid("Collections are not switched on (fi.collections.enabled).");
        List<String> errors = new ArrayList<>();
        if (!FiB1.COLLACT.equals(d.kind()) && Data.lng(d.data(), "amount") <= 0) errors.add("The amount must be positive.");
        String entry = Data.str(d.data(), "entryNumber");
        if (FiB1.DISPUTE.equals(d.kind()) && entry != null && !entry.isBlank() && ledger.findEntry(co, entry.trim()).isEmpty()) errors.add("Entry " + entry + " does not exist in company code " + co + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return FiB1.DISPUTE.equals(d.kind()) && Data.str(d.data(), "owner") == null && by != null ? d.put("owner", by.username()) : d;
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if (FiB1.DISPUTE.equals(d.kind()) && "resolve".equals(action)) return d.put("outcome", params == null ? null : params.get("outcome")).put("resolvedBy", by.username());
        return d;
    }
}
