package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.privacy.PersonalDataLocator;
import java.util.List;
import org.springframework.stereotype.Component;

/** The user account (name, e-mail, roles) of a person. Reported, not erasable here: an account is deactivated, never deleted, because the audit trail refers to it. */
@Component
public class IamLocator implements PersonalDataLocator {
    private final IamStore store;
    public IamLocator(IamStore store) { this.store = store; }
    @Override public String code() { return "IAM"; }

    @Override public List<Hit> find(String subject) {
        var byName = store.userByUsername(subject);
        long n = byName.isPresent() ? 1 : store.users().stream().filter(u -> subject.equalsIgnoreCase(u.email())).count();
        return n == 0 ? List.of() : List.of(new Hit(code(), "iam.app_user", "User account: name, e-mail, roles, sign-in history. Deactivated, never deleted (the audit trail refers to it)", n, false));
    }
}
