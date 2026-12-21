package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdW1;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Sales background jobs (SD-082). Each is opt-in (its name in alphavyne.jobs.names) and does nothing until its company-code key is set (fail closed: nothing runs for a company nobody named). Each runs as a service
 * principal that holds only the permissions of its own work.
 */
public final class SdW1Jobs {
    private SdW1Jobs() {}

    static Principal system(String label, String... perms) {
        return new Principal("system", "system", "Scheduler (" + label + ")", Set.of(perms), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    }

    /** Cancels sent quotations whose validity (plus grace days) has passed. */
    @Component
    public static class QuotationExpiryJob implements ScheduledJob {
        static final Principal SYSTEM = system("quotation expiry", "sd.quotation.cancel", "sd.quotation.read");
        private final SdW1Service svc; private final ConfigApi config; private final Clock clock; private final AuditLog audit;
        public QuotationExpiryJob(SdW1Service svc, ConfigApi config, Clock clock, AuditLog audit) { this.svc = svc; this.config = config; this.clock = clock; this.audit = audit; }
        @Override public String name() { return "sd-quotation-expiry"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        @Override public void run() {
            String co = config.string(SdW1.CFG_EXPIRY_JOB, null);
            if (co == null || co.isBlank()) return;
            List<String> done = svc.expireQuotations(co.trim(), LocalDate.now(clock), SYSTEM);
            if (!done.isEmpty()) audit.record(AuditEvent.of("system", "sd", "QUOTATIONS_EXPIRED", "SD_QUOTATION", co).withDetail(String.join(",", done)));
        }
    }

    /** Runs the collective billing for the company named in sd.jobs.billing_due_company; it posts only if sd.billing.run_post is on, otherwise it creates draft invoices. */
    @Component
    public static class BillingDueJob implements ScheduledJob {
        static final Principal SYSTEM = system("billing due", "sd.billingrun.execute", "sd.billing.create", "sd.billing.post", "sd.billing.read", "sd.delivery.read", "sd.order.read");
        private final SdB2Billing billing; private final ConfigApi config; private final Clock clock; private final AuditLog audit;
        public BillingDueJob(SdB2Billing billing, ConfigApi config, Clock clock, AuditLog audit) { this.billing = billing; this.config = config; this.clock = clock; this.audit = audit; }
        @Override public String name() { return "sd-billing-due"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        @Override public void run() {
            String co = config.string(SdW1.CFG_BILLING_JOB, null);
            if (co == null || co.isBlank()) return;
            Map<String, Object> r = billing.run(co.trim(), LocalDate.now(clock), null, false, SYSTEM);
            audit.record(AuditEvent.of("system", "sd", "BILLING_DUE_RUN", "SD_BILLING", co).withDetail("created " + r.get("created") + ", posted " + r.get("posted") + ", failed " + r.get("failed")));
        }
    }

    /** Logs the customers whose credit review is due. */
    @Component
    public static class CreditReviewJob implements ScheduledJob {
        private final SalesOrderService orders; private final ConfigApi config; private final Clock clock; private final AuditLog audit;
        public CreditReviewJob(SalesOrderService orders, ConfigApi config, Clock clock, AuditLog audit) { this.orders = orders; this.config = config; this.clock = clock; this.audit = audit; }
        @Override public String name() { return "sd-credit-review"; }
        @Override public Duration interval() { return Duration.ofHours(24); }
        @Override public void run() {
            String co = config.string(SdW1.CFG_CREDIT_JOB, null);
            if (co == null || co.isBlank()) return;
            List<Map<String, Object>> due = orders.creditRules().reviewsDue(LocalDate.now(clock));
            if (!due.isEmpty()) audit.record(AuditEvent.of("system", "sd", "CREDIT_REVIEWS_DUE", "SD_CREDIT", co).withDetail(due.size() + " customers: " + due.stream().limit(20).map(m -> String.valueOf(m.get("customer"))).reduce((a, b) -> a + "," + b).orElse("")));
        }
    }
}
