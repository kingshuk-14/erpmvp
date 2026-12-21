package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * MM-100: opt-in job ("mm-overdue" in alphavyne.jobs.names) that publishes one event {@code mm.po.delivery_overdue} per order with overdue lines, for the notification rules (Admin Console) to turn into
 * messages. Runs as a read-only service principal scoped to exactly one company code (MM_OVERDUE_COMPANY_CODE); it never changes an order.
 */
@Component
public class MmB2Jobs implements ScheduledJob {
    private final MmB2Reports reports;
    private final EventPublisher events;
    private final Clock clock;
    private final String property;
    private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;

    public MmB2Jobs(MmB2Reports reports, EventPublisher events, Clock clock, @Value("${alphavyne.jobs.mm-overdue.company-code:}") String company) { this(reports, events, clock, company, null); }

    /** A-1521: the company code comes from the property, else from the configuration key mm.w1.overdue_company, so the job needs no deployment setting. */
    @org.springframework.beans.factory.annotation.Autowired
    public MmB2Jobs(MmB2Reports reports, EventPublisher events, Clock clock, @Value("${alphavyne.jobs.mm-overdue.company-code:}") String company, com.alphaxine.alphavyne.platform.config.api.ConfigApi config) {
        this.reports = reports; this.events = events; this.clock = clock; this.property = company == null ? "" : company.trim(); this.config = config;
    }

    private String company() {
        if (!property.isEmpty() || config == null) return property;
        String c = config.string(com.alphaxine.alphavyne.mm.api.MmW1.CFG_OVERDUE_COMPANY, null);
        return c == null ? "" : c.trim();
    }

    @Override public String name() { return "mm-overdue"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    private boolean scoped() { String company = company(); return !company.isEmpty() && !company.equals(Principal.ALL) && !company.contains(","); }

    @Override public String startupProblem() { return scoped() ? null : "set MM_OVERDUE_COMPANY_CODE or the configuration key mm.w1.overdue_company to exactly one company code (not '*')"; }

    /** Publishes the events and returns how many orders were reported. */
    public int sweep(String companyCode, Principal who) {
        Map<String, Object> r = reports.openLines(companyCode, null, LocalDate.now(clock), true, who);
        Map<String, List<Map<String, Object>>> byPo = new java.util.LinkedHashMap<>();
        for (Object o : (List<?>) r.get("lines")) { @SuppressWarnings("unchecked") Map<String, Object> l = (Map<String, Object>) o; byPo.computeIfAbsent((String) l.get("po"), k -> new java.util.ArrayList<>()).add(l); }
        byPo.forEach((po, ls) -> events.publish("mm.po.delivery_overdue", companyCode, Data.mapOf("po", po, "vendor", ls.get(0).get("vendor"), "lines", ls.size(), "oldestDaysLate", ls.get(0).get("daysLate"), "date", LocalDate.now(clock).toString())));
        return byPo.size();
    }

    @Override
    public void run() {
        if (!scoped()) throw new IllegalStateException("mm-overdue: " + startupProblem());
        String company = company();
        sweep(company, new Principal("system", "system", "Scheduler (overdue deliveries)", Set.of(), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(company))));
    }
}
