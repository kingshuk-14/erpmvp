package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.internal.config.CrmA1Config;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

/** CRM-014: a prospect account becomes a customer when its first sales order is confirmed. Kept apart from the document hooks so the event subscriber does not depend on the event publisher. */
@Service
public class AccountPromotion {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final AuditLog audit;

    public AccountPromotion(RecordStores stores, ConfigApi config, Clock clock, AuditLog audit) { this.stores = stores; this.config = config; this.clock = clock; this.audit = audit; }

    /** Called for a confirmed sales order: a prospect account of that customer becomes a customer (only with {@code crm.account.auto_promote}). Idempotent. */
    public void onOrderConfirmed(String customer) {
        if (customer == null || !config.bool(CrmA1Config.ACCOUNT_AUTO, null)) return;
        for (Doc a : stores.of("crm").list(RecordStore.Query.of(CrmA1Types.ACCOUNT).status("PROSPECT").partner(customer).limit(1))) {
            Doc n = a.withStatus("CUSTOMER").put("firstOrderOn", LocalDate.now(clock).toString());
            if (stores.of("crm").update(n)) audit.record(AuditEvent.of("system", "crm", "become_customer", CrmA1Types.ACCOUNT, a.number()).withDetail("first sales order confirmed"));
        }
    }

}
