package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.ops.api.SystemIndicator;
import java.util.List;
import org.springframework.stereotype.Component;

/** The event outbox as health indicators (PLATFORM-113, 067): a growing backlog means the dispatcher is not running; dead events need a look and a retry. */
@Component
public class OutboxIndicator implements SystemIndicator {
    private final OutboxService outbox;

    public OutboxIndicator(OutboxService outbox) { this.outbox = outbox; }

    @Override public List<Indicator> indicators() {
        long pending = outbox.list("PENDING", 500).size(), dead = outbox.list("DEAD", 500).size();
        return List.of(new Indicator("events.outbox.pending", "Outbox events waiting (counted up to 500)", pending, pending >= 500 ? Severity.CRITICAL : pending >= 100 ? Severity.WARNING : Severity.OK,
                        "A growing backlog means the outbox-dispatch job is not running: check alphavyne.jobs.enabled and alphavyne.jobs.names, or run it from the Jobs table."),
                new Indicator("events.outbox.dead", "Outbox events parked as dead", dead, dead > 0 ? Severity.CRITICAL : Severity.OK, "Open the Outbox table, read the error, fix the cause, then retry dead events."));
    }
}
