package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logins of external customers (SD-009, CRM-007): a portal account ties one login to one customer and creates the login with the role CUSTOMER_PORTAL through the IAM
 * api. The initial password is handed over by Sales outside this system and is never stored; e-mail invitations are not sent (approval A-18). The customer must be on the allow-list ({@link PortalAccess}), and the portal serves no data until the one-time password has been replaced.
 */
@Service
public class CustomerPortalAccounts {
    public static final String ROLE = "CUSTOMER_PORTAL";
    static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._@-]{1,63}");
    private final RecordStores stores;
    private final LimitedAccounts logins;
    private final AuditLog audit;
    private final PortalAccess access;

    public CustomerPortalAccounts(RecordStores stores, LimitedAccounts logins, AuditLog audit, PortalAccess access) {
        this.access = access;
        this.stores = stores;
        this.logins = logins;
        this.audit = audit;
    }

    private RecordStore store() { return stores.of("sd"); }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String user = Data.str(d.data(), "username");
        if (user == null || !USERNAME.matcher(user).matches()) errors.add("The login name must be 2-64 characters: lower-case letters, digits, . _ @ -");
        for (Doc o : store().list(RecordStore.Query.of(SdExt.CUSTACCT).data("username", user).limit(10))) if (!o.number().equals(d.number())) errors.add("The login name " + user + " is already used by " + o.number() + ".");
        String customer = Data.str(d.data(), "customer") != null ? Data.str(d.data(), "customer") : d.partnerId();
        if (!access.isAllowed(customer)) errors.add("Customer " + customer + " is not on the portal allow-list (configuration key sd.portal.allowed_customers).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Transactional
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        String user = Data.str(d.data(), "username");
        switch (action) {
            case "provision" -> {
                access.requireEnabled();
                access.requireAllowed(d.partnerId());
                logins.create(user, Data.str(d.data(), "displayName"), Data.str(d.data(), "email"), Data.str(params, "initialPassword"), ROLE, by.username());
                audit.record(AuditEvent.of(by.username(), "sd", "CUSTOMER_PORTAL_LOGIN_CREATED", "SD_" + SdExt.CUSTACCT, d.number()).withDetail("login " + user + " for customer " + d.partnerId()));
                return d.put("provisionedBy", by.username());
            }
            case "disable" -> { logins.setActive(user, false, by.username()); return d; }
            case "enable" -> { access.requireAllowed(d.partnerId()); logins.setActive(user, true, by.username()); return d; }
            default -> { return d; }
        }
    }

    /** The active account of a signed-in login, if any. */
    public Doc activeFor(String username) {
        for (Doc a : store().list(RecordStore.Query.of(SdExt.CUSTACCT).data("username", username).limit(10))) if ("ACTIVE".equals(a.status())) return a;
        return null;
    }
}
