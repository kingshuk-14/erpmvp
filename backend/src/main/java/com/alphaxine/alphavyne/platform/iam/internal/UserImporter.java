package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * PLATFORM-075: CSV import of users with their roles and organisational scope. Goes through the same user creation as the Admin Console (password policy, roles must exist, ADMIN is
 * handed out only deliberately), and every new user must replace the given password at the first sign-in (A-820). Adds users only.
 */
@Component
public class UserImporter implements ImportHandler {
    private final IamService iam;
    private final IamStore store;

    public UserImporter(IamService iam, IamStore store) { this.iam = iam; this.store = store; }

    @Override public String code() { return "IAM_USER"; }
    @Override public String module() { return "iam"; }
    @Override public String title() { return "Users and roles"; }
    @Override public String description() { return "One row per user: login name, display name, e-mail, a first password (changed at first sign-in), roles and company codes / plants separated by semicolons. Adds users only. The ADMIN role cannot be imported."; }
    @Override public int order() { return 7; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("username", "Login name", "lower case, 2-64 characters", "a.sharma"), ImportColumn.req("displayName", "Name", "", "Anita Sharma"), ImportColumn.opt("email", "E-mail", "", "anita@example.com"),
                ImportColumn.req("password", "First password", "must meet the password policy; the user must change it", "Change-Me-0001"), ImportColumn.opt("roles", "Roles", "role codes separated by ;", "FINANCE_USER;BUYER"),
                ImportColumn.opt("companyCodes", "Company codes", "separated by ; (or *)", "1000"), ImportColumn.opt("plants", "Plants", "separated by ; (or *)", "1010"));
    }
    @Override public List<String> keyColumns() { return List.of("username"); }
    @Override public String permission() { return IamPermissions.USER_CREATE; }

    private static List<String> split(String v) { return v == null ? List.of() : Arrays.stream(v.split(";")).map(String::trim).filter(x -> !x.isEmpty()).toList(); }

    private IamService.NewUser user(ImportRow r) {
        Map<String, List<String>> scopes = new LinkedHashMap<>();
        if (!split(r.opt("companyCodes")).isEmpty()) scopes.put("COMPANY_CODE", split(r.opt("companyCodes")));
        if (!split(r.opt("plants")).isEmpty()) scopes.put("PLANT", split(r.opt("plants")));
        return new IamService.NewUser(r.opt("username"), r.opt("displayName"), r.opt("email"), r.opt("password"), split(r.opt("roles")), scopes);
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            if (!r.ok()) continue;
            String name = r.get("username").toLowerCase(java.util.Locale.ROOT);
            if (store.userByUsername(name).isPresent()) r.error("User " + name + " exists; change it in the Admin Console.");
            for (String role : split(r.opt("roles"))) {
                if (IamService.ADMIN_ROLE.equals(role)) r.error("The ADMIN role cannot be imported; hand it out in the Admin Console.");
                else if (store.role(role).isEmpty()) r.error("Unknown role: " + role);
            }
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try { IamService.UserView v = iam.createUser(user(r), cx.user().username()); iam.requirePasswordChange(v.id(), cx.user().username()); r.ref(v.username()); }
            catch (PlatformException e) { throw new IllegalStateException("Row " + r.number() + ": " + e.getMessage(), e); }
        }
    }
}
