package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logins of external suppliers (SRC-011): a portal account ties one login to one vendor (or to one applicant's registration) and creates the login with the role
 * SUPPLIER_PORTAL through the IAM api. The initial password is handed over by the buyer outside this system and is never stored; invitations by e-mail are not sent
 * (approvals A-26).
 */
@Service
public class PortalAccountService {
    public static final String ROLE = "SUPPLIER_PORTAL";
    static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._@-]{1,63}");
    private final SrcCore core;
    private final LimitedAccounts logins;

    public PortalAccountService(SrcCore core, LimitedAccounts logins) {
        this.core = core;
        this.logins = logins;
    }

    public Doc save(Doc d) {
        List<String> errors = new ArrayList<>();
        String user = Data.str(d.data(), "username");
        if (user == null || !USERNAME.matcher(user).matches()) errors.add("The login name must be 2-64 characters: lower-case letters, digits, . _ @ -");
        boolean vendor = Data.str(d.data(), "vendor") != null, reg = Data.str(d.data(), "registration") != null;
        if (vendor == reg) errors.add("Name either the vendor or the registration the login belongs to (not both, not neither).");
        for (Doc o : core.byField(SrcDocTypes.PORTALACCT, "username", user)) if (!o.number().equals(d.number())) errors.add("The login name " + user + " is already used by " + o.number() + ".");
        if (reg && core.store().find(SrcDocTypes.SUPPLIER_REG, Data.str(d.data(), "registration")).filter(r -> List.of("SUBMITTED", "UNDER_REVIEW", "INFO_REQUESTED").contains(r.status())).isEmpty()) errors.add("Only an open registration can have an applicant login.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Transactional
    public Doc act(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "provision" -> {
                logins.create(Data.str(d.data(), "username"), Data.str(d.data(), "displayName"), Data.str(d.data(), "email"), Data.str(params, "initialPassword"), ROLE, by.username());
                core.audit(by.username(), "PORTAL_LOGIN_CREATED", SrcDocTypes.PORTALACCT, d.number(), "login " + Data.str(d.data(), "username"));
                return d.put("provisionedBy", by.username()).put("provisionedOn", core.today().toString());
            }
            case "disable" -> { logins.setActive(Data.str(d.data(), "username"), false, by.username()); return d; }
            case "enable" -> { logins.setActive(Data.str(d.data(), "username"), true, by.username()); return d; }
            default -> { return d; }
        }
    }
}
