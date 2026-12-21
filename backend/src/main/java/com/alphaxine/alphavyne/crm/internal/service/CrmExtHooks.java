package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the later CRM documents. */
public final class CrmExtHooks {
    private CrmExtHooks() {}

    /** Replies to the customer are written by agents through the document API (author and sender are set here); the customer's own messages are written by the portal service. */
    @Component
    public static class TicketMessageHook implements DocHook {
        private final RecordStores stores;
        public TicketMessageHook(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.TICKETMSG; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            Doc t = stores.of("crm").find(CrmDocTypes.TICKET, Data.str(d.data(), "ticket")).orElseThrow(() -> new PlatformException.Invalid("Ticket " + Data.str(d.data(), "ticket") + " does not exist."));
            if ("CLOSED".equals(t.status())) throw new PlatformException.Invalid("Ticket " + t.number() + " is closed.");
            return d.put("from", Data.bool(d.data(), "internal") ? "INTERNAL" : "AGENT").put("author", by.username()).withPartner(t.partnerId());
        }
    }

    @Component
    public static class AccountLinkHook implements DocHook {
        private final AccountLinkRules s;
        public AccountLinkHook(AccountLinkRules s) { this.s = s; }
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.ACCOUNT_LINK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.linkBeforeSave(d).withPartner(Data.str(d.data(), "child")); }
    }

    @Component
    public static class TouchHook implements DocHook {
        @Override public String module() { return "crm"; }
        @Override public String kind() { return CrmDocTypes.TOUCH; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (Data.str(d.data(), "customer") == null && Data.str(d.data(), "lead") == null) throw new PlatformException.Invalid("Name the customer account or the lead that was reached.");
            return Data.str(d.data(), "customer") == null ? d : d.withPartner(Data.str(d.data(), "customer"));
        }
    }
}
