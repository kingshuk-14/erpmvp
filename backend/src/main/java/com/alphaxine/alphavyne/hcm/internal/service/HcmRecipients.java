package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.notify.api.RecipientResolver;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Relations the notification rules can name (PLATFORM-116): the employee a document is about, and that employee's manager. The employee is the document's {@code employee} field, or the
 * document itself when it is an employee record. Only active employees with a login or a work e-mail are returned; anything else yields nobody (a rule never fails the event).
 */
public final class HcmRecipients {
    private HcmRecipients() {}

    static Optional<Doc> subject(HcmCore core, RecipientResolver.Context c) {
        String n = HcmDocTypes.EMPLOYEE.equals(c.kind()) ? c.number() : Data.str(c.data(), "employee");
        return n == null ? Optional.empty() : core.store().find(HcmDocTypes.EMPLOYEE, n);
    }

    static List<RecipientResolver.Recipient> of(Optional<Doc> e) {
        if (e.isEmpty() || !"ACTIVE".equals(e.get().status())) return List.of();
        String login = Data.str(e.get().data(), "userName"), email = Data.str(e.get().data(), "email");
        return login == null && email == null ? List.of() : List.of(new RecipientResolver.Recipient(login, email, null));
    }

    @Component
    public static class EmployeeSelf implements RecipientResolver {
        private final HcmCore core;
        public EmployeeSelf(HcmCore core) { this.core = core; }
        @Override public String relation() { return "hcm.employee"; }
        @Override public String description() { return "The employee the document is about (its employee field)"; }
        @Override public List<Recipient> resolve(Context c) { return of(subject(core, c)); }
    }

    @Component
    public static class EmployeeManager implements RecipientResolver {
        private final HcmCore core;
        public EmployeeManager(HcmCore core) { this.core = core; }
        @Override public String relation() { return "hcm.employee_manager"; }
        @Override public String description() { return "The line manager of the employee the document is about"; }
        @Override public List<Recipient> resolve(Context c) {
            Optional<Doc> e = subject(core, c);
            String m = e.map(x -> Data.str(x.data(), "manager")).orElse(null);
            return m == null ? List.of() : of(core.store().find(HcmDocTypes.EMPLOYEE, m));
        }
    }
}
